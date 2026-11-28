package com.shik.app.transfer

import android.content.Context
import android.util.Base64
import com.shik.app.connection.QrReplayGuard
import com.shik.app.content.PendingSelectionStore
import com.shik.app.profile.ProfilePhotoStorage
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/**
 * Length-framed, authenticated, full-duplex persistent TCP transfer protocol (v5 - SHIKXFR5).
 * Once authenticated, both devices enter the same symmetric connection session and can send
 * and receive files in either direction without re-scanning QR codes or re-entering passwords,
 * until either side cancels the connection, exits the app, or turns off Wi-Fi.
 */
class SocketTransferEngine(private val context: Context) {
    @Volatile private var activeSocket: Socket? = null
    @Volatile private var listeningSocket: ServerSocket? = null
    @Volatile private var activeOutput: DataOutputStream? = null
    private val outputWriteLock = Any()
    private val cancelled = AtomicBoolean(false)
    @Volatile private var lastSendProgressNanos: Long = 0L
    @Volatile private var lastRecvProgressNanos: Long = 0L

    private class IncomingTransferState(
        val itemId: String,
        val name: String,
        val mimeType: String,
        val wireType: String,
        val announcedSize: Long,
        val pending: ReceivedDataProcessor.PendingDownload,
        val outputStream: OutputStream,
        val startedAtNanos: Long,
        var writtenPlain: Long = 0L,
        var chunkIndex: Int = 0
    )

    fun serve(
        bindAddress: String,
        preferredPort: Int,
        nonceBase64: String,
        expiresAtMillis: Long,
        localName: String,
        localAvatarId: String,
        localPhotoUri: String?
    ) {
        cancelled.set(false)
        lastSendProgressNanos = 0L
        lastRecvProgressNanos = 0L
        val nonce = try {
            Base64.decode(nonceBase64, Base64.NO_WRAP).also { require(it.size == NONCE_BYTES) }
        } catch (error: Throwable) {
            ReceiverServiceKeyStore.clearIfMatches(nonceBase64)
            throw error
        }
        val receiverKey = try {
            ReceiverServiceKeyStore.take(nonceBase64)
        } catch (error: Throwable) {
            nonce.fill(0)
            throw error
        }
        try {
            ReceiverSessionRegistry.register(nonceBase64, receiverKey, expiresAtMillis)
        } finally {
            receiverKey.fill(0)
        }
        val server = ServerSocket()
        listeningSocket = server
        try {
            server.reuseAddress = true
            val bindIp = InetAddress.getByName(bindAddress)
            try {
                server.bind(InetSocketAddress(bindIp, preferredPort), 4)
            } catch (_: BindException) {
                server.bind(InetSocketAddress(bindIp, 0), 4)
            }
            val boundPort = server.localPort
            TransferProgressStore.waiting(
                peerName = localName.ifBlank { "Shik" },
                listeningPort = boundPort,
                listeningNonce = nonceBase64,
                message = "Waiting for peer to connect…"
            )
            var authenticated = false
            var attempts = 0
            while (!cancelled.get() && System.currentTimeMillis() < expiresAtMillis && attempts < MAX_HANDSHAKE_ATTEMPTS && !authenticated) {
                server.soTimeout = (expiresAtMillis - System.currentTimeMillis()).coerceIn(1L, ACCEPT_TIMEOUT_MS.toLong()).toInt()
                val socket = try {
                    server.accept()
                } catch (_: java.net.SocketTimeoutException) {
                    break
                }
                attempts++
                activeSocket = socket
                socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                socket.tcpNoDelay = true
                val sessionKey = runCatching { authenticateReceiver(socket, nonce) }.getOrNull()
                if (sessionKey == null) {
                    runCatching { socket.close() }
                    activeSocket = null
                } else {
                    authenticated = true
                    runCatching { server.close() }
                    listeningSocket = null
                    SenderTransferQueue.initSession(nonceBase64, emptyList())
                    try {
                        socket.soTimeout = SOCKET_READ_TIMEOUT_MS
                        runPersistentFullDuplexSession(
                            socket = socket,
                            sessionKey = sessionKey,
                            nonce = nonce,
                            isHost = true,
                            localName = localName,
                            localAvatarId = localAvatarId,
                            localPhotoUri = localPhotoUri,
                            fallbackPeerName = "Shik"
                        )
                    } finally {
                        SenderTransferQueue.closeAndCleanup()
                        sessionKey.fill(0)
                        runCatching { socket.close() }
                        activeSocket = null
                    }
                }
            }
            if (!authenticated && !cancelled.get()) {
                throw IOException("No authenticated Shik peer connected before the QR expired.")
            }
        } finally {
            ReceiverSessionRegistry.clearIfMatches(nonceBase64)
            nonce.fill(0)
            runCatching { server.close() }
            listeningSocket = null
        }
    }

    fun send(
        host: String,
        port: Int,
        nonceBase64: String,
        sessionKey: ByteArray,
        expiresAtMillis: Long,
        peerName: String,
        peerAvatarId: String,
        senderName: String,
        senderAvatarId: String,
        senderPhotoUri: String?
    ) {
        cancelled.set(false)
        lastSendProgressNanos = 0L
        lastRecvProgressNanos = 0L
        require(port in 1..65535)
        require(sessionKey.size == 32)
        require(System.currentTimeMillis() <= expiresAtMillis) { "The QR session expired before connection started." }
        val selected = PendingSelectionStore.peek()

        TransferProgressStore.begin(
            role = TransferRole.SENDER,
            peerName = peerName,
            status = TransferStatus.PREPARING,
            message = if (selected.isNotEmpty()) "Preparing selected content…" else "Connecting to peer…",
            peerProfile = PeerProfileInfo(name = peerName.ifBlank { "Shik" }, presetAvatarId = peerAvatarId)
        )

        val initialSources = if (selected.isNotEmpty()) {
            try {
                TransferSourceFactory.prepare(context, selected)
            } catch (error: Throwable) {
                sessionKey.fill(0)
                throw error
            }
        } else {
            emptyList()
        }

        val initialItems = SenderTransferQueue.initSession(nonceBase64, initialSources)
        if (initialItems.isNotEmpty()) {
            TransferProgressStore.setItems(initialItems)
        }

        var nonce: ByteArray? = null
        try {
            val sessionNonce = Base64.decode(nonceBase64, Base64.NO_WRAP)
            nonce = sessionNonce
            require(sessionNonce.size == NONCE_BYTES)
            check(!cancelled.get()) { "Connection cancelled during preparation." }
            val totalBytes = SenderTransferQueue.currentTotalBytes()
            require(totalBytes <= MAX_TOTAL_BYTES) { "The selected content exceeds Shik's 32 GB transfer limit." }

            TransferProgressStore.update {
                it.copy(status = TransferStatus.CONNECTING, message = "Connecting to peer…")
            }

            val socket = Socket()
            activeSocket = socket
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                authenticateSender(socket, sessionNonce, sessionKey)
                require(System.currentTimeMillis() <= expiresAtMillis) { "The QR session expired during authentication." }
                if (!QrReplayGuard.consume(nonceBase64)) throw SecurityException("This QR session has already been used.")
                PendingSelectionStore.clear()

                socket.soTimeout = SOCKET_READ_TIMEOUT_MS
                runPersistentFullDuplexSession(
                    socket = socket,
                    sessionKey = sessionKey,
                    nonce = sessionNonce,
                    isHost = false,
                    localName = senderName,
                    localAvatarId = senderAvatarId,
                    localPhotoUri = senderPhotoUri,
                    fallbackPeerName = peerName
                )
            } finally {
                runCatching { socket.close() }
                activeSocket = null
            }
        } finally {
            nonce?.fill(0)
            SenderTransferQueue.closeAndCleanup()
            sessionKey.fill(0)
        }
    }

    fun isCancelled(): Boolean = cancelled.get()

    fun disconnectGracefully() {
        if (cancelled.compareAndSet(false, true)) {
            val out = activeOutput
            if (out != null) {
                runCatching {
                    synchronized(outputWriteLock) {
                        out.writeByte(FRAME_DISCONNECT)
                        out.writeInt(END_MARKER)
                        out.flush()
                    }
                }
            }
        }
        SenderTransferQueue.closeAndCleanup()
        runCatching { activeSocket?.close() }
        runCatching { listeningSocket?.close() }
    }

    fun cancel() {
        disconnectGracefully()
    }

    private fun authenticateReceiver(socket: Socket, nonce: ByteArray): ByteArray? {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))

        val challenge = ByteArray(TransferSessionCrypto.CHALLENGE_BYTES).also(SecureRandom()::nextBytes)
        output.write(MAGIC)
        output.writeInt(PROTOCOL_VERSION)
        output.write(nonce)
        output.write(challenge)
        output.flush()

        val magic = ByteArray(MAGIC.size)
        input.readFully(magic)
        if (!magic.contentEquals(MAGIC) || input.readInt() != PROTOCOL_VERSION) {
            challenge.fill(0)
            return null
        }
        val suppliedNonce = ByteArray(NONCE_BYTES)
        input.readFully(suppliedNonce)
        val proof = ByteArray(PROOF_BYTES)
        input.readFully(proof)
        val sessionKey = ReceiverSessionRegistry.authenticate(suppliedNonce, challenge, proof)
        suppliedNonce.fill(0)
        proof.fill(0)
        if (sessionKey == null) {
            output.writeByte(0)
            output.flush()
            challenge.fill(0)
            return null
        }
        val serverProof = TransferSessionCrypto.serverProof(sessionKey, nonce, challenge)
        challenge.fill(0)
        output.writeByte(1)
        output.write(serverProof)
        output.flush()
        serverProof.fill(0)
        TransferProgressStore.update {
            it.copy(status = TransferStatus.AUTHENTICATING, message = "Authenticated Shik peer. Exchanging profiles…")
        }
        return sessionKey
    }

    private fun authenticateSender(socket: Socket, nonce: ByteArray, sessionKey: ByteArray) {
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val magic = ByteArray(MAGIC.size)
        input.readFully(magic)
        require(magic.contentEquals(MAGIC) && input.readInt() == PROTOCOL_VERSION) {
            "Peer uses an incompatible Shik transfer protocol."
        }
        val receiverNonce = ByteArray(NONCE_BYTES)
        input.readFully(receiverNonce)
        require(TransferSessionCrypto.constantTimeEquals(nonce, receiverNonce)) {
            "Peer challenge belongs to a different QR session."
        }
        val challenge = ByteArray(TransferSessionCrypto.CHALLENGE_BYTES)
        input.readFully(challenge)
        val proof = TransferSessionCrypto.clientProof(sessionKey, nonce, challenge)
        output.write(MAGIC)
        output.writeInt(PROTOCOL_VERSION)
        output.write(nonce)
        output.write(proof)
        output.flush()
        proof.fill(0)
        receiverNonce.fill(0)
        val accepted = input.readUnsignedByte()
        if (accepted != 1) {
            challenge.fill(0)
            throw SecurityException("Peer rejected the QR session. Generate a new QR code.")
        }
        val serverProof = ByteArray(PROOF_BYTES)
        input.readFully(serverProof)
        val expected = TransferSessionCrypto.serverProof(sessionKey, nonce, challenge)
        val valid = TransferSessionCrypto.constantTimeEquals(expected, serverProof)
        expected.fill(0)
        serverProof.fill(0)
        challenge.fill(0)
        if (!valid) throw SecurityException("Peer authentication failed.")
    }

    private fun runPersistentFullDuplexSession(
        socket: Socket,
        sessionKey: ByteArray,
        nonce: ByteArray,
        isHost: Boolean,
        localName: String,
        localAvatarId: String,
        localPhotoUri: String?,
        fallbackPeerName: String
    ) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))
        activeOutput = output

        TransferProgressStore.update {
            it.copy(status = TransferStatus.AUTHENTICATING, message = "Exchanging verified profiles…")
        }

        val localProfileJson = buildProfileJson(
            name = localName.ifBlank { "Shik" },
            avatarId = localAvatarId,
            photoBytes = ProfilePhotoStorage.encodePeerThumbnail(context, localPhotoUri)
        )

        val peerProfile: PeerProfileInfo = if (isHost) {
            val clientProfileJson = readEncryptedJsonFrame(input, sessionKey, profileAad(nonce, "CLIENT"), MAX_PROFILE_FRAME_BYTES)
            writeEncryptedJsonFrame(output, sessionKey, profileAad(nonce, "HOST"), localProfileJson)
            output.flush()
            parseProfileJson(clientProfileJson, fallbackPeerName.ifBlank { "Shik" })
        } else {
            writeEncryptedJsonFrame(output, sessionKey, profileAad(nonce, "CLIENT"), localProfileJson)
            output.flush()
            val hostProfileJson = readEncryptedJsonFrame(input, sessionKey, profileAad(nonce, "HOST"), MAX_PROFILE_FRAME_BYTES)
            parseProfileJson(hostProfileJson, fallbackPeerName.ifBlank { "Shik" })
        }

        TransferProgressStore.connected(peerProfile, "Connected to ${peerProfile.name}")

        val sessionEnded = AtomicBoolean(false)
        val peerDisconnected = AtomicBoolean(false)
        val asyncFailure = AtomicReference<Throwable?>(null)
        val pendingReadyAcks = ConcurrentHashMap<Int, CompletableFuture<Boolean>>()
        val pendingDoneAcks = ConcurrentHashMap<Int, CompletableFuture<Boolean>>()
        val incomingStreams = HashMap<Int, IncomingTransferState>()

        val keepAliveThread = Thread({
            while (!cancelled.get() && !sessionEnded.get()) {
                try {
                    Thread.sleep(KEEPALIVE_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
                if (cancelled.get() || sessionEnded.get()) break
                runCatching {
                    synchronized(outputWriteLock) {
                        if (!cancelled.get() && !sessionEnded.get()) {
                            output.writeByte(FRAME_KEEPALIVE)
                            output.flush()
                        }
                    }
                }
            }
        }, "Shik-KeepAlive").apply {
            isDaemon = true
            start()
        }

        val senderThread = Thread({
            var localSeq = 0
            try {
                while (!cancelled.get() && !sessionEnded.get()) {
                    val entry = SenderTransferQueue.awaitNextQueued { cancelled.get() || sessionEnded.get() } ?: break
                    if (entry.cancelRequested.get()) {
                        SenderTransferQueue.markCancelledAfterAbort(entry)
                        TransferProgressStore.markItemCancelled(entry.id)
                        TransferProgressStore.refreshIdleState()
                        continue
                    }

                    val wireSeq = (localSeq shl 1) or (if (isHost) 0 else 1)
                    localSeq++

                    val source = entry.prepared
                    val itemJson = JSONObject().apply {
                        put("index", wireSeq)
                        put("id", entry.id)
                        put("name", source.name)
                        put("mimeType", source.mimeType)
                        put("wireType", source.wireType)
                        put("sizeBytes", source.sizeBytes)
                    }

                    val readyFuture = CompletableFuture<Boolean>()
                    val doneFuture = CompletableFuture<Boolean>()
                    pendingReadyAcks[wireSeq] = readyFuture
                    pendingDoneAcks[wireSeq] = doneFuture

                    synchronized(outputWriteLock) {
                        output.writeByte(FRAME_ITEM_START)
                        output.writeInt(wireSeq)
                        writeEncryptedJsonFrame(output, sessionKey, itemAad(nonce, wireSeq), itemJson)
                        output.flush()
                    }

                    val accepted = readyFuture.get(ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    if (!accepted) {
                        pendingDoneAcks.remove(wireSeq)
                        throw IOException("Peer rejected ${source.name}.")
                    }

                    TransferProgressStore.markItemTransferring(entry.id, source.name)
                    TransferProgressStore.update { it.copy(message = "Sending ${source.name}") }

                    var fileBytes = 0L
                    var chunkIndex = 0
                    var itemAborted = false
                    val itemStartedAt = System.nanoTime()

                    source.openStream().use { stream ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        try {
                            while (!cancelled.get() && !sessionEnded.get()) {
                                if (entry.cancelRequested.get()) {
                                    itemAborted = true
                                    break
                                }
                                val count = stream.read(buffer)
                                if (count < 0) break
                                if (count == 0) continue
                                fileBytes += count
                                require(fileBytes <= source.sizeBytes) { "The content length changed while sending ${source.name}." }
                                val encryptedChunk = TransferChunkCrypto.encrypt(
                                    sessionKey = sessionKey,
                                    nonce = nonce,
                                    fileIndex = wireSeq,
                                    fileName = source.name,
                                    fileSize = source.sizeBytes,
                                    chunkIndex = chunkIndex,
                                    plain = buffer,
                                    offset = 0,
                                    length = count
                                )
                                synchronized(outputWriteLock) {
                                    output.writeByte(FRAME_ITEM_CHUNK)
                                    output.writeInt(wireSeq)
                                    output.writeInt(count)
                                    output.write(encryptedChunk.iv)
                                    output.writeInt(encryptedChunk.ciphertextAndTag.size)
                                    output.write(encryptedChunk.ciphertextAndTag)
                                    if (chunkIndex % 4 == 3) {
                                        output.flush()
                                    }
                                }
                                encryptedChunk.iv.fill(0)
                                encryptedChunk.ciphertextAndTag.fill(0)
                                chunkIndex++
                                updateSendProgress(
                                    itemId = entry.id,
                                    itemTransferred = fileBytes,
                                    itemTotal = source.sizeBytes,
                                    fileName = source.name,
                                    startedAtNanos = itemStartedAt
                                )
                            }
                            if (!itemAborted && !cancelled.get() && !sessionEnded.get()) {
                                require(fileBytes == source.sizeBytes) { "The content length changed while sending ${source.name}." }
                            }
                        } finally {
                            buffer.fill(0)
                        }
                    }

                    if (cancelled.get() || sessionEnded.get()) {
                        pendingDoneAcks.remove(wireSeq)
                        break
                    }

                    if (itemAborted) {
                        synchronized(outputWriteLock) {
                            output.writeByte(FRAME_ITEM_ABORT)
                            output.writeInt(wireSeq)
                            output.flush()
                        }
                        val abortedOk = doneFuture.get(ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        if (!abortedOk) throw IOException("Peer failed to abort ${source.name}.")
                        SenderTransferQueue.markCancelledAfterAbort(entry)
                        TransferProgressStore.markItemCancelled(entry.id)
                    } else {
                        synchronized(outputWriteLock) {
                            output.writeByte(FRAME_ITEM_EOF)
                            output.writeInt(wireSeq)
                            output.flush()
                        }
                        val savedOk = doneFuture.get(ACK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        if (!savedOk) throw IOException("Peer could not save ${source.name}.")
                        SenderTransferQueue.markCompleted(entry)
                        TransferProgressStore.markItemCompleted(entry.id)
                    }

                    if (!SenderTransferQueue.hasPendingOutgoing()) {
                        TransferProgressStore.refreshIdleState()
                    }
                }
            } catch (error: Throwable) {
                if (!cancelled.get() && !sessionEnded.get()) {
                    asyncFailure.compareAndSet(null, error)
                    sessionEnded.set(true)
                    runCatching { socket.close() }
                }
            } finally {
                pendingReadyAcks.values.forEach { it.complete(false) }
                pendingDoneAcks.values.forEach { it.complete(false) }
            }
        }, "Shik-SendLoop").apply {
            isDaemon = true
            start()
        }

        try {
            val expectedPeerParity = if (isHost) 1 else 0
            var cumulativeIncomingBytes = 0L

            while (!cancelled.get() && !sessionEnded.get()) {
                val frameType = try {
                    input.readUnsignedByte()
                } catch (_: EOFException) {
                    break
                }
                when (frameType) {
                    FRAME_KEEPALIVE -> {
                        // Heartbeat keeps persistent tunnel healthy without closing idle sessions.
                    }
                    FRAME_DISCONNECT -> {
                        require(input.readInt() == END_MARKER) { "Malformed disconnect marker." }
                        peerDisconnected.set(true)
                        sessionEnded.set(true)
                        break
                    }
                    FRAME_ITEM_READY -> {
                        val wireSeq = input.readInt()
                        val accepted = input.readUnsignedByte() == 1
                        pendingReadyAcks.remove(wireSeq)?.complete(accepted)
                    }
                    FRAME_ITEM_DONE_ACK -> {
                        val wireSeq = input.readInt()
                        val ok = input.readUnsignedByte() == 1
                        pendingDoneAcks.remove(wireSeq)?.complete(ok)
                    }
                    FRAME_ITEM_START -> {
                        val wireSeq = input.readInt()
                        require(wireSeq >= 0 && (wireSeq and 1) == expectedPeerParity) {
                            "Peer sent an invalid item sequence parity."
                        }
                        require(!incomingStreams.containsKey(wireSeq)) {
                            "Duplicate active transfer stream $wireSeq."
                        }
                        val itemJson = readEncryptedJsonFrame(input, sessionKey, itemAad(nonce, wireSeq), MAX_ITEM_HEADER_BYTES)
                        require(itemJson.getInt("index") == wireSeq) { "Transfer item sequence mismatch." }
                        val itemId = "in_${wireSeq}_" + itemJson.optString("id").take(48).ifBlank { "item" }
                        val name = sanitizeIncomingName(itemJson.getString("name"))
                        val mimeType = itemJson.optString("mimeType", "application/octet-stream").take(128)
                        val wireType = itemJson.getString("wireType")
                        require(wireType in ALLOWED_WIRE_TYPES) { "Unsupported transfer item type." }
                        val announcedSize = itemJson.getLong("sizeBytes")
                        require(announcedSize in 0..MAX_ITEM_BYTES) { "File size exceeds Shik's transfer limit." }
                        cumulativeIncomingBytes += announcedSize
                        require(cumulativeIncomingBytes <= MAX_TOTAL_BYTES) { "Transfer exceeds Shik's 32 GB session limit." }

                        val pending = ReceivedDataProcessor.createPendingDownload(context, name, mimeType)
                        val outStream = try {
                            pending.outputStream()
                        } catch (e: Throwable) {
                            pending.abort()
                            synchronized(outputWriteLock) {
                                output.writeByte(FRAME_ITEM_READY)
                                output.writeInt(wireSeq)
                                output.writeByte(0)
                                output.flush()
                            }
                            throw e
                        }

                        incomingStreams[wireSeq] = IncomingTransferState(
                            itemId = itemId,
                            name = name,
                            mimeType = mimeType,
                            wireType = wireType,
                            announcedSize = announcedSize,
                            pending = pending,
                            outputStream = outStream,
                            startedAtNanos = System.nanoTime()
                        )
                        TransferProgressStore.upsertIncomingItem(
                            TransferItemProgress(
                                id = itemId,
                                name = name,
                                wireType = wireType,
                                totalBytes = announcedSize,
                                transferredBytes = 0L,
                                status = TransferItemStatus.TRANSFERRING,
                                direction = TransferDirection.INCOMING
                            )
                        )
                        synchronized(outputWriteLock) {
                            output.writeByte(FRAME_ITEM_READY)
                            output.writeInt(wireSeq)
                            output.writeByte(1)
                            output.flush()
                        }
                    }
                    FRAME_ITEM_CHUNK -> {
                        val wireSeq = input.readInt()
                        val state = incomingStreams[wireSeq]
                            ?: throw IOException("Received chunk for unknown item $wireSeq.")
                        val plainCount = input.readInt()
                        require(plainCount in 1..BUFFER_SIZE && state.writtenPlain + plainCount <= state.announcedSize) {
                            "Invalid encrypted chunk size."
                        }
                        val iv = ByteArray(GCM_IV_BYTES)
                        input.readFully(iv)
                        val encryptedLength = input.readInt()
                        require(encryptedLength == plainCount + GCM_TAG_BYTES.toInt()) {
                            "Encrypted chunk length is invalid."
                        }
                        val encryptedChunk = ByteArray(encryptedLength)
                        input.readFully(encryptedChunk)
                        val plainChunk = try {
                            TransferChunkCrypto.decrypt(
                                sessionKey = sessionKey,
                                nonce = nonce,
                                fileIndex = wireSeq,
                                fileName = state.name,
                                fileSize = state.announcedSize,
                                chunkIndex = state.chunkIndex,
                                plainLength = plainCount,
                                iv = iv,
                                ciphertextAndTag = encryptedChunk
                            )
                        } finally {
                            iv.fill(0)
                            encryptedChunk.fill(0)
                        }
                        try {
                            state.outputStream.write(plainChunk)
                            state.writtenPlain += plainChunk.size
                        } finally {
                            plainChunk.fill(0)
                        }
                        state.chunkIndex++
                        updateRecvProgress(state)
                    }
                    FRAME_ITEM_ABORT -> {
                        val wireSeq = input.readInt()
                        val state = incomingStreams.remove(wireSeq)
                        if (state != null) {
                            runCatching { state.outputStream.close() }
                            state.pending.abort()
                            cumulativeIncomingBytes = (cumulativeIncomingBytes - state.announcedSize).coerceAtLeast(0L)
                            TransferProgressStore.markItemCancelled(state.itemId)
                            TransferProgressStore.refreshIdleState()
                        }
                        synchronized(outputWriteLock) {
                            output.writeByte(FRAME_ITEM_DONE_ACK)
                            output.writeInt(wireSeq)
                            output.writeByte(1)
                            output.flush()
                        }
                    }
                    FRAME_ITEM_EOF -> {
                        val wireSeq = input.readInt()
                        val state = incomingStreams.remove(wireSeq)
                            ?: throw IOException("Received EOF for unknown item $wireSeq.")
                        try {
                            state.outputStream.close()
                            require(state.writtenPlain == state.announcedSize) {
                                "Decrypted file size does not match metadata."
                            }
                            val published = state.pending.publish(state.wireType, state.announcedSize)
                            val finalFile = if (published.wireType == "CONTACT_VCF" || published.wireType == "CONTACT_JSON") {
                                ReceivedDataProcessor.importContactsIfPermitted(context, published)
                            } else {
                                published
                            }
                            TransferProgressStore.markItemCompleted(state.itemId, finalFile)
                            TransferProgressStore.refreshIdleState()
                            synchronized(outputWriteLock) {
                                output.writeByte(FRAME_ITEM_DONE_ACK)
                                output.writeInt(wireSeq)
                                output.writeByte(1)
                                output.flush()
                            }
                        } catch (error: Throwable) {
                            state.pending.abort()
                            runCatching {
                                synchronized(outputWriteLock) {
                                    output.writeByte(FRAME_ITEM_DONE_ACK)
                                    output.writeInt(wireSeq)
                                    output.writeByte(0)
                                    output.flush()
                                }
                            }
                            throw error
                        }
                    }
                    else -> throw IOException("Unexpected transfer frame type: $frameType")
                }
            }

            asyncFailure.get()?.let { throw it }

            if (cancelled.get()) {
                TransferProgressStore.cancel("Connection closed.")
            } else if (peerDisconnected.get()) {
                TransferProgressStore.cancel("${peerProfile.name} ended the connection.")
            } else {
                throw IOException("Connection with ${peerProfile.name} was lost.")
            }
        } finally {
            sessionEnded.set(true)
            activeOutput = null
            incomingStreams.values.forEach { state ->
                runCatching { state.outputStream.close() }
                state.pending.abort()
            }
            incomingStreams.clear()
            pendingReadyAcks.values.forEach { it.complete(false) }
            pendingDoneAcks.values.forEach { it.complete(false) }
            SenderTransferQueue.closeAndCleanup()
            keepAliveThread.interrupt()
            senderThread.interrupt()
            runCatching { senderThread.join(1_500L) }
        }
    }

    private fun updateSendProgress(
        itemId: String,
        itemTransferred: Long,
        itemTotal: Long,
        fileName: String,
        startedAtNanos: Long
    ) {
        val now = System.nanoTime()
        if (now - lastSendProgressNanos < PROGRESS_UPDATE_INTERVAL_NANOS && itemTransferred < itemTotal) return
        lastSendProgressNanos = now
        val elapsedSeconds = ((now - startedAtNanos).coerceAtLeast(1L)) / 1_000_000_000.0
        val speed = (itemTransferred / elapsedSeconds).toLong().coerceAtLeast(0L)
        val snapshot = TransferProgressStore.state.value
        val remaining = (snapshot.totalBytes - snapshot.transferredBytes).coerceAtLeast(0L)
        val eta = if (speed > 0L && remaining > 0L) remaining / speed else null
        TransferProgressStore.update { it.copy(currentFileName = fileName, status = TransferStatus.TRANSFERRING) }
        TransferProgressStore.updateItemProgress(
            itemId = itemId,
            itemTransferredBytes = itemTransferred,
            overallTransferredBytes = null,
            speedBytesPerSecond = speed,
            etaSeconds = eta
        )
    }

    private fun updateRecvProgress(state: IncomingTransferState) {
        val now = System.nanoTime()
        if (now - lastRecvProgressNanos < PROGRESS_UPDATE_INTERVAL_NANOS && state.writtenPlain < state.announcedSize) return
        lastRecvProgressNanos = now
        val elapsedSeconds = ((now - state.startedAtNanos).coerceAtLeast(1L)) / 1_000_000_000.0
        val speed = (state.writtenPlain / elapsedSeconds).toLong().coerceAtLeast(0L)
        val snapshot = TransferProgressStore.state.value
        val remaining = (snapshot.totalBytes - snapshot.transferredBytes).coerceAtLeast(0L)
        val eta = if (speed > 0L && remaining > 0L) remaining / speed else null
        TransferProgressStore.update { it.copy(currentFileName = state.name, status = TransferStatus.TRANSFERRING) }
        TransferProgressStore.updateItemProgress(
            itemId = state.itemId,
            itemTransferredBytes = state.writtenPlain,
            overallTransferredBytes = null,
            speedBytesPerSecond = speed,
            etaSeconds = eta
        )
    }

    private fun buildProfileJson(name: String, avatarId: String, photoBytes: ByteArray?): JSONObject =
        JSONObject().apply {
            put("name", name.replace(Regex("[\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(64).ifBlank { "Shik" })
            put("avatarId", avatarId.take(24).ifBlank { "blue" })
            if (photoBytes != null && photoBytes.isNotEmpty()) {
                put("avatarBase64", Base64.encodeToString(photoBytes, Base64.NO_WRAP))
            }
        }

    private fun parseProfileJson(json: JSONObject, fallbackName: String): PeerProfileInfo {
        val name = json.optString("name", fallbackName)
            .replace(Regex("[\\/:*?\"<>|\\u0000-\\u001F]"), "_")
            .trim().take(64).ifBlank { fallbackName }
        val avatarId = json.optString("avatarId", "blue").take(24).ifBlank { "blue" }
        val avatarBase64 = json.optString("avatarBase64", "")
        val photoBytes = if (avatarBase64.isNotBlank()) {
            runCatching {
                val decoded = Base64.decode(avatarBase64, Base64.NO_WRAP)
                if (decoded.size <= MAX_AVATAR_BYTES) decoded else null
            }.getOrNull()
        } else null
        return PeerProfileInfo(name = name, presetAvatarId = avatarId, photoBytes = photoBytes)
    }

    private fun writeEncryptedJsonFrame(
        output: DataOutputStream,
        sessionKey: ByteArray,
        aad: ByteArray,
        json: JSONObject
    ) {
        val plain = json.toString().toByteArray(Charsets.UTF_8)
        val iv = ByteArray(GCM_IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val encrypted = try {
            cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
        output.write(iv)
        output.writeInt(encrypted.size)
        output.write(encrypted)
        iv.fill(0)
        encrypted.fill(0)
    }

    private fun readEncryptedJsonFrame(
        input: DataInputStream,
        sessionKey: ByteArray,
        aad: ByteArray,
        maxPlainBytes: Int
    ): JSONObject {
        val iv = ByteArray(GCM_IV_BYTES)
        input.readFully(iv)
        val encryptedLength = input.readInt()
        require(encryptedLength in (GCM_TAG_BYTES.toInt() + 1)..(maxPlainBytes + GCM_TAG_BYTES.toInt())) {
            "Encrypted control frame size is invalid."
        }
        val encrypted = ByteArray(encryptedLength)
        input.readFully(encrypted)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val plain = try {
            cipher.doFinal(encrypted)
        } finally {
            iv.fill(0)
            encrypted.fill(0)
        }
        return try {
            require(plain.size in 1..maxPlainBytes) { "Decrypted control frame exceeds limit." }
            JSONObject(String(plain, Charsets.UTF_8))
        } finally {
            plain.fill(0)
        }
    }

    private fun profileAad(nonce: ByteArray, side: String): ByteArray =
        "SHIK-PROFILE-v5|${Base64.encodeToString(nonce, Base64.NO_WRAP)}|$side".toByteArray(Charsets.UTF_8)

    private fun itemAad(nonce: ByteArray, index: Int): ByteArray =
        "SHIK-ITEM-v5|${Base64.encodeToString(nonce, Base64.NO_WRAP)}|$index".toByteArray(Charsets.UTF_8)

    private fun sanitizeIncomingName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(120)
        require(cleaned.isNotBlank() && cleaned != "." && cleaned != "..")
        return cleaned
    }

    companion object {
        const val PROTOCOL_VERSION = 5
        const val BUFFER_SIZE = 65_536
        const val NONCE_BYTES = 24
        const val PROOF_BYTES = 32
        private const val FRAME_ITEM_START = 1
        private const val FRAME_ITEM_CHUNK = 2
        private const val FRAME_ITEM_EOF = 3
        private const val FRAME_ITEM_ABORT = 4
        private const val FRAME_KEEPALIVE = 6
        private const val FRAME_ITEM_READY = 7
        private const val FRAME_ITEM_DONE_ACK = 8
        private const val FRAME_DISCONNECT = 9
        private const val GCM_IV_BYTES = TransferChunkCrypto.IV_BYTES
        private const val GCM_TAG_BYTES = 16L
        private const val GCM_TAG_BITS = 128
        const val END_MARKER = 0x5348494B
        private val MAGIC = "SHIKXFR5".toByteArray(Charsets.US_ASCII)
        private const val MAX_ITEM_HEADER_BYTES = 8 * 1024
        private const val MAX_PROFILE_FRAME_BYTES = 96 * 1024
        private const val MAX_AVATAR_BYTES = 64 * 1024
        private const val MAX_ITEM_BYTES = 8L * 1024L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 32L * 1024L * 1024L * 1024L
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val HANDSHAKE_TIMEOUT_MS = 8_000
        private const val SOCKET_READ_TIMEOUT_MS = 35_000
        private const val KEEPALIVE_INTERVAL_MS = 10_000L
        private const val ACK_TIMEOUT_SECONDS = 30L
        private const val ACCEPT_TIMEOUT_MS = 181_000
        private const val PROGRESS_UPDATE_INTERVAL_NANOS = 120_000_000L
        private const val MAX_HANDSHAKE_ATTEMPTS = 5
        private val ALLOWED_WIRE_TYPES = setOf("APK", "APK_BUNDLE", "MEDIA", "FILE", "CONTACT_VCF", "CONTACT_JSON")
    }
}
