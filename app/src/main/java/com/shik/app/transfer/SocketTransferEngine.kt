package com.shik.app.transfer

import android.content.Context
import android.util.Base64
import com.shik.app.connection.QrReplayGuard
import com.shik.app.content.PendingSelectionStore
import com.shik.app.profile.ProfilePhotoStorage
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Length-framed, authenticated TCP transfer protocol (v4).
 * Supports encrypted peer profile exchange, per-item live progress, mid-transfer queue
 * appending, and individual item cancellation/abort without corrupting published files.
 */
class SocketTransferEngine(private val context: Context) {
    @Volatile private var activeSocket: Socket? = null
    @Volatile private var listeningSocket: ServerSocket? = null
    private val cancelled = AtomicBoolean(false)
    @Volatile private var lastProgressUpdateNanos: Long = 0L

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
        lastProgressUpdateNanos = 0L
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
                message = "Waiting for sender to connect…"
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
                    try {
                        socket.soTimeout = SOCKET_TIMEOUT_MS
                        receiveFiles(
                            socket = socket,
                            sessionKey = sessionKey,
                            nonce = nonce,
                            localName = localName,
                            localAvatarId = localAvatarId,
                            localPhotoUri = localPhotoUri
                        )
                    } finally {
                        sessionKey.fill(0)
                        runCatching { socket.close() }
                        activeSocket = null
                    }
                }
            }
            if (!authenticated && !cancelled.get()) {
                throw IOException("No authenticated Shik sender connected before the QR expired.")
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
        lastProgressUpdateNanos = 0L
        require(port in 1..65535)
        require(sessionKey.size == 32)
        require(System.currentTimeMillis() <= expiresAtMillis) { "The QR session expired before transfer started." }
        val selected = PendingSelectionStore.peek()
        require(selected.isNotEmpty()) { "No selected content remains in the transfer queue." }

        TransferProgressStore.begin(
            role = TransferRole.SENDER,
            peerName = peerName,
            status = TransferStatus.PREPARING,
            message = "Preparing selected content…",
            peerProfile = PeerProfileInfo(name = peerName.ifBlank { "Shik" }, presetAvatarId = peerAvatarId)
        )

        val initialSources = try {
            TransferSourceFactory.prepare(context, selected)
        } catch (error: Throwable) {
            sessionKey.fill(0)
            throw error
        }

        val initialItems = SenderTransferQueue.initSession(nonceBase64, initialSources)
        TransferProgressStore.setItems(initialItems)

        var nonce: ByteArray? = null
        try {
            val sessionNonce = Base64.decode(nonceBase64, Base64.NO_WRAP)
            nonce = sessionNonce
            require(sessionNonce.size == NONCE_BYTES)
            check(!cancelled.get()) { "Transfer cancelled during preparation." }
            require(SenderTransferQueue.activeItemCount() in 1..MAX_ITEMS) { "Invalid transfer item count." }
            val totalBytes = SenderTransferQueue.currentTotalBytes()
            require(totalBytes <= MAX_TOTAL_BYTES) { "The selected content exceeds Shik's 32 GB transfer limit." }

            TransferProgressStore.update {
                it.copy(status = TransferStatus.CONNECTING, message = "Connecting to receiver…")
            }

            val socket = Socket()
            activeSocket = socket
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                authenticateSender(socket, sessionNonce, sessionKey)
                require(System.currentTimeMillis() <= expiresAtMillis) { "The QR session expired during authentication." }
                if (!QrReplayGuard.consume(nonceBase64)) throw SecurityException("This QR session has already been used.")

                sendFiles(
                    socket = socket,
                    sessionKey = sessionKey,
                    nonce = sessionNonce,
                    fallbackPeerName = peerName,
                    senderName = senderName,
                    senderAvatarId = senderAvatarId,
                    senderPhotoUri = senderPhotoUri
                )
                PendingSelectionStore.clear()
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

    fun cancel() {
        cancelled.set(true)
        runCatching { activeSocket?.close() }
        runCatching { listeningSocket?.close() }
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
        TransferProgressStore.update { it.copy(status = TransferStatus.AUTHENTICATING, message = "Authenticated Shik sender. Exchanging profiles…") }
        return sessionKey
    }

    private fun authenticateSender(socket: Socket, nonce: ByteArray, sessionKey: ByteArray) {
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val magic = ByteArray(MAGIC.size)
        input.readFully(magic)
        require(magic.contentEquals(MAGIC) && input.readInt() == PROTOCOL_VERSION) {
            "Receiver uses an incompatible Shik transfer protocol."
        }
        val receiverNonce = ByteArray(NONCE_BYTES)
        input.readFully(receiverNonce)
        require(TransferSessionCrypto.constantTimeEquals(nonce, receiverNonce)) {
            "Receiver challenge belongs to a different QR session."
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
            throw SecurityException("Receiver rejected the QR session. Generate a new QR code.")
        }
        val serverProof = ByteArray(PROOF_BYTES)
        input.readFully(serverProof)
        val expected = TransferSessionCrypto.serverProof(sessionKey, nonce, challenge)
        val valid = TransferSessionCrypto.constantTimeEquals(expected, serverProof)
        expected.fill(0)
        serverProof.fill(0)
        challenge.fill(0)
        if (!valid) throw SecurityException("Receiver authentication failed.")
    }

    private fun sendFiles(
        socket: Socket,
        sessionKey: ByteArray,
        nonce: ByteArray,
        fallbackPeerName: String,
        senderName: String,
        senderAvatarId: String,
        senderPhotoUri: String?
    ) {
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))

        TransferProgressStore.update {
            it.copy(status = TransferStatus.AUTHENTICATING, message = "Exchanging verified profiles…")
        }

        // Exchange encrypted peer profile thumbnails.
        val localProfileJson = buildProfileJson(
            name = senderName.ifBlank { "Shik sender" },
            avatarId = senderAvatarId,
            photoBytes = ProfilePhotoStorage.encodePeerThumbnail(context, senderPhotoUri)
        )
        writeEncryptedJsonFrame(output, sessionKey, profileAad(nonce, "SENDER"), localProfileJson)
        output.flush()

        val receiverProfileJson = readEncryptedJsonFrame(input, sessionKey, profileAad(nonce, "RECEIVER"), MAX_PROFILE_FRAME_BYTES)
        val receiverProfile = parseProfileJson(receiverProfileJson, fallbackPeerName.ifBlank { "Shik" })
        TransferProgressStore.setPeerProfile(receiverProfile)

        var overallBytes = 0L
        var itemIndex = 0
        var completedCount = 0
        val startedAt = System.nanoTime()

        while (true) {
            check(!cancelled.get()) { "Transfer cancelled." }
            val entry = SenderTransferQueue.pollNextQueuedOrClose() ?: break
            if (entry.cancelRequested.get()) {
                SenderTransferQueue.markCancelledAfterAbort(entry)
                TransferProgressStore.markItemCancelled(entry.id)
                continue
            }

            val source = entry.prepared
            val itemJson = JSONObject().apply {
                put("index", itemIndex)
                put("id", entry.id)
                put("name", source.name)
                put("mimeType", source.mimeType)
                put("wireType", source.wireType)
                put("sizeBytes", source.sizeBytes)
            }
            output.writeByte(FRAME_ITEM_START)
            writeEncryptedJsonFrame(output, sessionKey, itemAad(nonce, itemIndex), itemJson)
            output.flush()
            if (input.readUnsignedByte() != 1) {
                throw IOException("Receiver rejected ${source.name}.")
            }

            TransferProgressStore.markItemTransferring(entry.id, source.name)
            TransferProgressStore.update { it.copy(message = "Sending ${source.name}") }

            var fileBytes = 0L
            var chunkIndex = 0
            var itemAborted = false

            source.openStream().use { stream ->
                val buffer = ByteArray(BUFFER_SIZE)
                try {
                    while (true) {
                        check(!cancelled.get()) { "Transfer cancelled." }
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
                            fileIndex = itemIndex,
                            fileName = source.name,
                            fileSize = source.sizeBytes,
                            chunkIndex = chunkIndex,
                            plain = buffer,
                            offset = 0,
                            length = count
                        )
                        output.writeByte(FRAME_ITEM_CHUNK)
                        output.writeInt(count)
                        output.write(encryptedChunk.iv)
                        output.writeInt(encryptedChunk.ciphertextAndTag.size)
                        output.write(encryptedChunk.ciphertextAndTag)
                        encryptedChunk.iv.fill(0)
                        encryptedChunk.ciphertextAndTag.fill(0)
                        chunkIndex++
                        overallBytes += count
                        updateProgress(
                            itemId = entry.id,
                            itemTransferred = fileBytes,
                            overallTransferred = overallBytes,
                            fileName = source.name,
                            startedAt = startedAt
                        )
                    }
                    if (!itemAborted) {
                        require(fileBytes == source.sizeBytes) { "The content length changed while sending ${source.name}." }
                    }
                } finally {
                    buffer.fill(0)
                }
            }

            if (itemAborted) {
                output.writeByte(FRAME_ITEM_ABORT)
                output.flush()
                if (input.readUnsignedByte() != 1) {
                    throw IOException("Receiver failed to abort ${source.name}.")
                }
                overallBytes = (overallBytes - fileBytes).coerceAtLeast(0L)
                SenderTransferQueue.markCancelledAfterAbort(entry)
                TransferProgressStore.markItemCancelled(entry.id)
            } else {
                output.writeByte(FRAME_ITEM_EOF)
                output.flush()
                if (input.readUnsignedByte() != 1) {
                    throw IOException("Receiver could not save ${source.name}.")
                }
                SenderTransferQueue.markCompleted(entry)
                TransferProgressStore.markItemCompleted(entry.id)
                completedCount++
            }
            itemIndex++
        }

        output.writeByte(FRAME_SESSION_END)
        output.writeInt(END_MARKER)
        output.flush()
        if (input.readUnsignedByte() != 1) throw IOException("Receiver did not confirm the completed transfer.")
        TransferProgressStore.complete("All $completedCount item(s) were sent to ${receiverProfile.name}.")
    }

    private fun receiveFiles(
        socket: Socket,
        sessionKey: ByteArray,
        nonce: ByteArray,
        localName: String,
        localAvatarId: String,
        localPhotoUri: String?
    ) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))

        val senderProfileJson = readEncryptedJsonFrame(input, sessionKey, profileAad(nonce, "SENDER"), MAX_PROFILE_FRAME_BYTES)
        val senderProfile = parseProfileJson(senderProfileJson, "Shik sender")
        TransferProgressStore.setPeerProfile(senderProfile)
        TransferProgressStore.update {
            it.copy(status = TransferStatus.AUTHENTICATING, message = "Connected to ${senderProfile.name}")
        }

        val localProfileJson = buildProfileJson(
            name = localName.ifBlank { "Shik" },
            avatarId = localAvatarId,
            photoBytes = ProfilePhotoStorage.encodePeerThumbnail(context, localPhotoUri)
        )
        writeEncryptedJsonFrame(output, sessionKey, profileAad(nonce, "RECEIVER"), localProfileJson)
        output.flush()

        val received = ArrayList<ReceivedFile>()
        var expectedIndex = 0
        var cumulativeBytes = 0L
        var overallBytes = 0L
        val startedAt = System.nanoTime()

        while (true) {
            check(!cancelled.get()) { "Transfer cancelled." }
            val frameType = input.readUnsignedByte()
            if (frameType == FRAME_SESSION_END) {
                require(input.readInt() == END_MARKER) { "The sender did not finish the transfer cleanly." }
                output.writeByte(1)
                output.flush()
                break
            }
            require(frameType == FRAME_ITEM_START) { "Unexpected transfer frame type: $frameType" }
            require(expectedIndex < MAX_ITEMS) { "Transfer exceeds maximum item limit." }

            val itemJson = readEncryptedJsonFrame(input, sessionKey, itemAad(nonce, expectedIndex), MAX_ITEM_HEADER_BYTES)
            require(itemJson.getInt("index") == expectedIndex) { "Transfer item order mismatch." }
            val itemId = itemJson.optString("id").take(64).ifBlank { "item_$expectedIndex" }
            val name = sanitizeIncomingName(itemJson.getString("name"))
            val mimeType = itemJson.optString("mimeType", "application/octet-stream").take(128)
            val wireType = itemJson.getString("wireType")
            require(wireType in ALLOWED_WIRE_TYPES) { "Unsupported transfer item type." }
            val announcedSize = itemJson.getLong("sizeBytes")
            require(announcedSize in 0..MAX_ITEM_BYTES) { "File size exceeds Shik's transfer limit." }
            cumulativeBytes += announcedSize
            require(cumulativeBytes <= MAX_TOTAL_BYTES) { "The transfer exceeds Shik's 32 GB limit." }

            val pending = ReceivedDataProcessor.createPendingDownload(context, name, mimeType)
            TransferProgressStore.upsertIncomingItem(
                TransferItemProgress(
                    id = itemId,
                    name = name,
                    wireType = wireType,
                    totalBytes = announcedSize,
                    transferredBytes = 0L,
                    status = TransferItemStatus.TRANSFERRING
                )
            )
            TransferProgressStore.update {
                it.copy(
                    status = TransferStatus.TRANSFERRING,
                    currentFileName = name,
                    message = "Receiving $name"
                )
            }
            output.writeByte(1)
            output.flush()

            var writtenPlain = 0L
            try {
                var itemAborted = false
                pending.outputStream().use { outputStream ->
                    var chunkIndex = 0
                    while (true) {
                        check(!cancelled.get()) { "Transfer cancelled." }
                        val innerType = try {
                            input.readUnsignedByte()
                        } catch (e: EOFException) {
                            throw EOFException("The sender disconnected during $name.")
                        }
                        when (innerType) {
                            FRAME_ITEM_EOF -> break
                            FRAME_ITEM_ABORT -> {
                                itemAborted = true
                                break
                            }
                            FRAME_ITEM_CHUNK -> {
                                val plainCount = input.readInt()
                                require(plainCount in 1..BUFFER_SIZE && writtenPlain + plainCount <= announcedSize) {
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
                                        fileIndex = expectedIndex,
                                        fileName = name,
                                        fileSize = announcedSize,
                                        chunkIndex = chunkIndex,
                                        plainLength = plainCount,
                                        iv = iv,
                                        ciphertextAndTag = encryptedChunk
                                    )
                                } finally {
                                    iv.fill(0)
                                    encryptedChunk.fill(0)
                                }
                                try {
                                    outputStream.write(plainChunk)
                                    writtenPlain += plainChunk.size
                                    overallBytes += plainChunk.size
                                } finally {
                                    plainChunk.fill(0)
                                }
                                chunkIndex++
                                updateProgress(
                                    itemId = itemId,
                                    itemTransferred = writtenPlain,
                                    overallTransferred = overallBytes,
                                    fileName = name,
                                    startedAt = startedAt
                                )
                            }
                            else -> throw IOException("Unexpected inner frame type: $innerType")
                        }
                    }
                    if (!itemAborted) {
                        require(writtenPlain == announcedSize) { "Decrypted file size does not match metadata." }
                    }
                }
                if (itemAborted) {
                    pending.abort()
                    overallBytes = (overallBytes - writtenPlain).coerceAtLeast(0L)
                    cumulativeBytes = (cumulativeBytes - announcedSize).coerceAtLeast(0L)
                    TransferProgressStore.markItemCancelled(itemId)
                    output.writeByte(1)
                    output.flush()
                } else {
                    val published = pending.publish(wireType, announcedSize)
                    val finalFile = if (published.wireType == "CONTACT_VCF" || published.wireType == "CONTACT_JSON") {
                        ReceivedDataProcessor.importContactsIfPermitted(context, published)
                    } else published
                    received += finalFile
                    TransferProgressStore.markItemCompleted(itemId, finalFile)
                    output.writeByte(1)
                    output.flush()
                }
            } catch (error: Throwable) {
                pending.abort()
                runCatching { output.writeByte(0); output.flush() }
                throw error
            }
            expectedIndex++
        }

        TransferProgressStore.update { it.copy(status = TransferStatus.PROCESSING, message = "Finalizing received content…") }
        TransferProgressStore.complete("Received ${received.size} item(s) from ${senderProfile.name}.", received)
    }

    private fun updateProgress(
        itemId: String,
        itemTransferred: Long,
        overallTransferred: Long,
        fileName: String,
        startedAt: Long
    ) {
        val now = System.nanoTime()
        if (now - lastProgressUpdateNanos < PROGRESS_UPDATE_INTERVAL_NANOS) return
        lastProgressUpdateNanos = now
        val elapsedSeconds = ((now - startedAt).coerceAtLeast(1L)) / 1_000_000_000.0
        val speed = (overallTransferred / elapsedSeconds).toLong().coerceAtLeast(0L)
        val total = TransferProgressStore.state.value.totalBytes
        val remaining = (total - overallTransferred).coerceAtLeast(0L)
        val eta = if (speed > 0L && total > 0L) remaining / speed else null
        TransferProgressStore.update { it.copy(currentFileName = fileName, status = TransferStatus.TRANSFERRING) }
        TransferProgressStore.updateItemProgress(
            itemId = itemId,
            itemTransferredBytes = itemTransferred,
            overallTransferredBytes = overallTransferred,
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
        "SHIK-PROFILE-v4|${Base64.encodeToString(nonce, Base64.NO_WRAP)}|$side".toByteArray(Charsets.UTF_8)

    private fun itemAad(nonce: ByteArray, index: Int): ByteArray =
        "SHIK-ITEM-v4|${Base64.encodeToString(nonce, Base64.NO_WRAP)}|$index".toByteArray(Charsets.UTF_8)

    private fun sanitizeIncomingName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(120)
        require(cleaned.isNotBlank() && cleaned != "." && cleaned != "..")
        return cleaned
    }

    companion object {
        const val PROTOCOL_VERSION = 4
        const val BUFFER_SIZE = 65_536
        const val NONCE_BYTES = 24
        const val PROOF_BYTES = 32
        private const val FRAME_ITEM_START = 1
        private const val FRAME_ITEM_CHUNK = 2
        private const val FRAME_ITEM_EOF = 3
        private const val FRAME_ITEM_ABORT = 4
        private const val FRAME_SESSION_END = 5
        private const val GCM_IV_BYTES = TransferChunkCrypto.IV_BYTES
        private const val GCM_TAG_BYTES = 16L
        private const val GCM_TAG_BITS = 128
        const val END_MARKER = 0x5348494B
        private val MAGIC = "SHIKXFR4".toByteArray(Charsets.US_ASCII)
        private const val MAX_ITEM_HEADER_BYTES = 8 * 1024
        private const val MAX_PROFILE_FRAME_BYTES = 96 * 1024
        private const val MAX_AVATAR_BYTES = 64 * 1024
        private const val MAX_ITEMS = 500
        private const val MAX_ITEM_BYTES = 8L * 1024L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 32L * 1024L * 1024L * 1024L
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val HANDSHAKE_TIMEOUT_MS = 8_000
        private const val SOCKET_TIMEOUT_MS = 120_000
        private const val ACCEPT_TIMEOUT_MS = 181_000
        private const val PROGRESS_UPDATE_INTERVAL_NANOS = 120_000_000L
        private const val MAX_HANDSHAKE_ATTEMPTS = 5
        private val ALLOWED_WIRE_TYPES = setOf("APK", "APK_BUNDLE", "MEDIA", "FILE", "CONTACT_VCF", "CONTACT_JSON")
    }
}
