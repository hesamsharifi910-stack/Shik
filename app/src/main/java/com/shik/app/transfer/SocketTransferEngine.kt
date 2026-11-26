package com.shik.app.transfer

import android.content.Context
import android.util.Base64
import com.shik.app.content.PendingSelectionStore
import com.shik.app.connection.QrReplayGuard
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

/** Length-framed, authenticated TCP transfer protocol. All file streams use a 64 KiB buffer. */
class SocketTransferEngine(private val context: Context) {
    @Volatile private var activeSocket: Socket? = null
    @Volatile private var listeningSocket: ServerSocket? = null
    private val cancelled = AtomicBoolean(false)
    @Volatile private var lastProgressUpdateNanos: Long = 0L

    fun serve(
        bindAddress: String,
        port: Int,
        nonceBase64: String,
        expiresAtMillis: Long,
        peerName: String
    ) {
        cancelled.set(false)
        lastProgressUpdateNanos = 0L
        val nonce = try {
            Base64.decode(nonceBase64, Base64.NO_WRAP).also { require(it.size == NONCE_BYTES) }
        } catch (error: Throwable) {
            ReceiverServiceKeyStore.clear()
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
            server.bind(InetSocketAddress(InetAddress.getByName(bindAddress), port), 1)
            server.soTimeout = ACCEPT_TIMEOUT_MS
            TransferProgressStore.waiting(peerName, "Waiting for sender to connect…")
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
                        receiveFiles(socket, sessionKey, nonce, peerName)
                    } finally {
                        sessionKey.fill(0)
                        runCatching { socket.close() }
                        activeSocket = null
                    }
                }
            }
            if (!authenticated && !cancelled.get()) throw IOException("No authenticated Shik sender connected before the QR expired.")
        } finally {
            ReceiverSessionRegistry.clear()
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
        senderName: String
    ) {
        cancelled.set(false)
        lastProgressUpdateNanos = 0L
        require(port in 1..65535)
        require(sessionKey.size == 32)
        require(System.currentTimeMillis() <= expiresAtMillis) { "The QR session expired before transfer started." }
        val selected = PendingSelectionStore.peek()
        require(selected.isNotEmpty()) { "No selected content remains in the transfer queue." }
        TransferProgressStore.begin(TransferRole.SENDER, peerName, TransferStatus.PREPARING, "Preparing selected content…")
        val sources = try {
            TransferSourceFactory.prepare(context, selected)
        } catch (error: Throwable) {
            sessionKey.fill(0)
            throw error
        }
        var nonce: ByteArray? = null
        try {
            val sessionNonce = Base64.decode(nonceBase64, Base64.NO_WRAP)
            nonce = sessionNonce
            require(sessionNonce.size == NONCE_BYTES)
            check(!cancelled.get()) { "Transfer cancelled during preparation." }
            require(sources.size in 1..MAX_ITEMS) { "Invalid transfer item count." }
            val totalBytes = sources.sumOf { it.sizeBytes }
            require(totalBytes <= MAX_TOTAL_BYTES) { "The selected content exceeds Shik's 32 GB transfer limit." }
            TransferProgressStore.update {
                it.copy(status = TransferStatus.CONNECTING, totalFiles = sources.size, totalBytes = totalBytes, message = "Connecting to receiver…")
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
                sendFiles(socket, sources, totalBytes, sessionKey, sessionNonce, peerName, senderName)
                PendingSelectionStore.clear()
            } finally {
                runCatching { socket.close() }
                activeSocket = null
            }
        } finally {
            nonce?.fill(0)
            sources.forEach { runCatching { it.cleanup() } }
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

        // Receiver-driven challenge makes a captured client proof unusable in a later session.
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
        TransferProgressStore.update { it.copy(status = TransferStatus.AUTHENTICATING, message = "Authenticated Shik sender. Preparing transfer…") }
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
        sources: List<PreparedTransferItem>,
        totalBytes: Long,
        sessionKey: ByteArray,
        nonce: ByteArray,
        peerName: String,
        senderName: String
    ) {
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val metadata = JSONArray().apply {
            sources.forEachIndexed { index, item ->
                put(JSONObject().apply {
                    put("index", index)
                    put("name", item.name)
                    put("mimeType", item.mimeType)
                    put("wireType", item.wireType)
                    put("sizeBytes", item.sizeBytes)
                })
            }
        }
        val header = JSONObject().apply {
            put("magic", "SHIK-DATA")
            put("version", PROTOCOL_VERSION)
            put("senderName", senderName.take(64))
            put("files", metadata)
        }.toString().toByteArray(Charsets.UTF_8)
        require(header.size in 1..MAX_METADATA_BYTES) { "Transfer metadata is too large." }
        val metadataIv = ByteArray(GCM_IV_BYTES).also { SecureRandom().nextBytes(it) }
        val metadataCipher = Cipher.getInstance("AES/GCM/NoPadding")
        metadataCipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, metadataIv))
        metadataCipher.updateAAD(metadataAad(nonce))
        val encryptedHeader = try {
            metadataCipher.doFinal(header)
        } finally {
            header.fill(0)
        }
        val metadataFrameLength = metadataIv.size + encryptedHeader.size
        require(metadataFrameLength <= MAX_METADATA_BYTES + GCM_IV_BYTES + GCM_TAG_BYTES) { "Encrypted transfer metadata is too large." }
        output.writeInt(metadataFrameLength)
        output.write(metadataIv)
        output.write(encryptedHeader)
        output.flush()
        metadataIv.fill(0)
        encryptedHeader.fill(0)
        if (input.readUnsignedByte() != 1) throw IOException("Receiver rejected the transfer metadata.")

        var overallBytes = 0L
        val startedAt = System.nanoTime()
        sources.forEachIndexed { index, source ->
            check(!cancelled.get()) { "Transfer cancelled." }
            TransferProgressStore.update {
                it.copy(status = TransferStatus.TRANSFERRING, currentFileName = source.name, completedFiles = index, message = "Sending ${source.name}")
            }
            output.writeLong(source.sizeBytes)
            source.openStream().use { stream ->
                val buffer = ByteArray(BUFFER_SIZE)
                var fileBytes = 0L
                var chunkIndex = 0
                try {
                    while (true) {
                        check(!cancelled.get()) { "Transfer cancelled." }
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        fileBytes += count
                        require(fileBytes <= source.sizeBytes) { "The content length changed while sending ${source.name}." }
                        val encryptedChunk = TransferChunkCrypto.encrypt(
                            sessionKey = sessionKey,
                            nonce = nonce,
                            fileIndex = index,
                            fileName = source.name,
                            fileSize = source.sizeBytes,
                            chunkIndex = chunkIndex,
                            plain = buffer,
                            offset = 0,
                            length = count
                        )
                        output.writeInt(count)
                        output.write(encryptedChunk.iv)
                        output.writeInt(encryptedChunk.ciphertextAndTag.size)
                        output.write(encryptedChunk.ciphertextAndTag)
                        encryptedChunk.iv.fill(0)
                        encryptedChunk.ciphertextAndTag.fill(0)
                        chunkIndex++
                        overallBytes += count
                        updateProgress(overallBytes, totalBytes, index, sources.size, source.name, startedAt, TransferRole.SENDER)
                    }
                    require(fileBytes == source.sizeBytes) { "The content length changed while sending ${source.name}." }
                } finally {
                    buffer.fill(0)
                }
            }
            output.writeInt(0) // End-of-file chunk marker.
            output.flush()
            if (input.readUnsignedByte() != 1) throw IOException("Receiver could not save ${source.name}.")
            TransferProgressStore.update { current ->
                current.copy(
                    completedFiles = index + 1,
                    completedFileNames = current.completedFileNames + source.name
                )
            }
        }
        output.writeInt(END_MARKER)
        output.flush()
        if (input.readUnsignedByte() != 1) throw IOException("Receiver did not confirm the completed transfer.")
        TransferProgressStore.complete("All ${sources.size} item(s) were sent to $peerName.")
    }

    private fun receiveFiles(socket: Socket, sessionKey: ByteArray, nonce: ByteArray, peerName: String) {
        val input = DataInputStream(BufferedInputStream(socket.getInputStream(), BUFFER_SIZE))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE))
        val encryptedHeaderLength = input.readInt()
        require(encryptedHeaderLength in (GCM_IV_BYTES + GCM_TAG_BYTES.toInt() + 1)..(MAX_METADATA_BYTES + GCM_IV_BYTES + GCM_TAG_BYTES.toInt())) {
            "Invalid encrypted transfer metadata length."
        }
        val metadataIv = ByteArray(GCM_IV_BYTES)
        input.readFully(metadataIv)
        val encryptedHeader = ByteArray(encryptedHeaderLength - GCM_IV_BYTES)
        input.readFully(encryptedHeader)
        val metadataCipher = Cipher.getInstance("AES/GCM/NoPadding")
        metadataCipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(GCM_TAG_BITS, metadataIv))
        metadataCipher.updateAAD(metadataAad(nonce))
        val headerBytes = try {
            metadataCipher.doFinal(encryptedHeader)
        } finally {
            metadataIv.fill(0)
            encryptedHeader.fill(0)
        }
        require(headerBytes.size in 1..MAX_METADATA_BYTES) { "Decrypted transfer metadata is too large." }
        val header = try {
            JSONObject(String(headerBytes, Charsets.UTF_8))
        } finally {
            headerBytes.fill(0)
        }
        require(header.getString("magic") == "SHIK-DATA" && header.getInt("version") == PROTOCOL_VERSION) {
            "Unsupported Shik transfer protocol."
        }
        val senderName = header.optString("senderName", "Shik sender")
            .replace(Regex("[\\/:*?\"<>|\u0000-\u001F]"), "_")
            .trim().take(64).ifBlank { "Shik sender" }
        TransferProgressStore.update { it.copy(peerName = senderName, message = "Authenticated sender: $senderName") }
        val filesJson = header.getJSONArray("files")
        require(filesJson.length() in 1..MAX_ITEMS) { "Invalid number of transfer items." }
        val files = (0 until filesJson.length()).map { index ->
            val item = filesJson.getJSONObject(index)
            require(item.getInt("index") == index) { "Transfer metadata item order is invalid." }
            val name = sanitizeIncomingName(item.getString("name"))
            val mimeType = item.optString("mimeType", "application/octet-stream").take(128)
            val wireType = item.getString("wireType")
            require(wireType in ALLOWED_WIRE_TYPES) { "Unsupported transfer item type." }
            val size = item.getLong("sizeBytes")
            require(size in 0..MAX_ITEM_BYTES) { "File size exceeds Shik's transfer limit." }
            WireTransferItem(name, mimeType, wireType, size)
        }
        val totalBytes = files.sumOf { it.sizeBytes }
        require(totalBytes <= MAX_TOTAL_BYTES) { "The transfer exceeds Shik's total transfer limit." }
        TransferProgressStore.update { current ->
            current.copy(
                status = TransferStatus.AUTHENTICATING,
                totalFiles = files.size,
                totalBytes = totalBytes,
                peerName = senderName,
                message = "Authenticated sender: $senderName"
            )
        }
        output.writeByte(1)
        output.flush()

        val received = ArrayList<ReceivedFile>(files.size)
        var overallBytes = 0L
        val startedAt = System.nanoTime()
        files.forEachIndexed { index, metadata ->
            check(!cancelled.get()) { "Transfer cancelled." }
            val announcedSize = input.readLong()
            require(announcedSize == metadata.sizeBytes) { "The announced file size does not match metadata." }
            TransferProgressStore.update {
                it.copy(
                    status = TransferStatus.TRANSFERRING,
                    totalFiles = files.size,
                    totalBytes = totalBytes,
                    completedFiles = index,
                    currentFileName = metadata.name,
                    message = "Receiving ${metadata.name}"
                )
            }
            val pending = ReceivedDataProcessor.createPendingDownload(context, metadata.name, metadata.mimeType)
            try {
                pending.outputStream().use { outputStream ->
                    var writtenPlain = 0L
                    var chunkIndex = 0
                    while (true) {
                        check(!cancelled.get()) { "Transfer cancelled." }
                        val plainCount = try { input.readInt() } catch (e: EOFException) {
                            throw EOFException("The sender disconnected during ${metadata.name}.")
                        }
                        if (plainCount == 0) break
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
                                fileIndex = index,
                                fileName = metadata.name,
                                fileSize = metadata.sizeBytes,
                                chunkIndex = chunkIndex,
                                plainLength = plainCount,
                                iv = iv,
                                ciphertextAndTag = encryptedChunk
                            ) // Verify the chunk tag before writing any plaintext to the pending file.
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
                        updateProgress(overallBytes, totalBytes, index, files.size, metadata.name, startedAt, TransferRole.RECEIVER)
                    }
                    require(writtenPlain == announcedSize) { "Decrypted file size does not match metadata." }
                }
                val receivedFile = pending.publish(metadata.wireType, metadata.sizeBytes)
                received += receivedFile
                TransferProgressStore.update { current ->
                    current.copy(
                        completedFiles = index + 1,
                        receivedFiles = received.toList()
                    )
                }
                output.writeByte(1)
                output.flush()
            } catch (error: Throwable) {
                pending.abort()
                runCatching { output.writeByte(0); output.flush() }
                throw error
            }
        }
        require(input.readInt() == END_MARKER) { "The sender did not finish the transfer cleanly." }
        output.writeByte(1)
        output.flush()
        TransferProgressStore.update { it.copy(status = TransferStatus.PROCESSING, message = "Finalizing received content…") }
        val processed = received.map { file ->
            if (file.wireType == "CONTACT_VCF" || file.wireType == "CONTACT_JSON") {
                ReceivedDataProcessor.importContactsIfPermitted(context, file)
            } else file
        }
        TransferProgressStore.complete("Received ${processed.size} item(s) from $senderName.", processed)
    }

    private fun updateProgress(
        transferred: Long,
        total: Long,
        completed: Int,
        count: Int,
        fileName: String,
        startedAt: Long,
        role: TransferRole
    ) {
        val now = System.nanoTime()
        if (transferred < total && now - lastProgressUpdateNanos < PROGRESS_UPDATE_INTERVAL_NANOS) return
        lastProgressUpdateNanos = now
        val elapsedSeconds = ((now - startedAt).coerceAtLeast(1L)) / 1_000_000_000.0
        val speed = (transferred / elapsedSeconds).toLong().coerceAtLeast(0L)
        val remaining = (total - transferred).coerceAtLeast(0L)
        val eta = if (speed > 0L) remaining / speed else null
        TransferProgressStore.update {
            it.copy(
                role = role,
                status = TransferStatus.TRANSFERRING,
                currentFileName = fileName,
                completedFiles = completed,
                totalFiles = count,
                transferredBytes = transferred,
                totalBytes = total,
                speedBytesPerSecond = speed,
                etaSeconds = eta
            )
        }
    }

    private fun metadataAad(nonce: ByteArray): ByteArray =
        "SHIK-META-v3|${Base64.encodeToString(nonce, Base64.NO_WRAP)}".toByteArray(Charsets.UTF_8)

    private fun sanitizeIncomingName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().take(120)
        require(cleaned.isNotBlank() && cleaned != "." && cleaned != "..")
        return cleaned
    }

    companion object {
        const val PROTOCOL_VERSION = 3
        const val BUFFER_SIZE = 65_536
        const val NONCE_BYTES = 24
        const val PROOF_BYTES = 32
        private const val GCM_IV_BYTES = TransferChunkCrypto.IV_BYTES
        private const val GCM_TAG_BYTES = 16L
        const val END_MARKER = 0x5348494B
        private val MAGIC = "SHIKXFR3".toByteArray(Charsets.US_ASCII)
        private const val MAX_METADATA_BYTES = 512 * 1024
        private const val MAX_ITEMS = 500
        private const val MAX_ITEM_BYTES = 8L * 1024L * 1024L * 1024L
        private const val MAX_TOTAL_BYTES = 32L * 1024L * 1024L * 1024L
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val HANDSHAKE_TIMEOUT_MS = 8_000
        private const val SOCKET_TIMEOUT_MS = 120_000
        private const val ACCEPT_TIMEOUT_MS = 181_000
        private const val PROGRESS_UPDATE_INTERVAL_NANOS = 150_000_000L
        private const val MAX_HANDSHAKE_ATTEMPTS = 5
        private val ALLOWED_WIRE_TYPES = setOf("APK", "APK_BUNDLE", "MEDIA", "FILE", "CONTACT_VCF", "CONTACT_JSON")
    }
}
