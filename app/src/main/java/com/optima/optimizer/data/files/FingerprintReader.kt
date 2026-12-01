package com.optima.optimizer.data.files

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.optima.optimizer.domain.model.FileItem
import com.optima.optimizer.domain.usecase.FingerprintSource
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest

/** Reads file content through a file path (full access) or a MediaStore URI (media access). */
class FingerprintReader(private val context: Context) : FingerprintSource {

    private fun open(item: FileItem): ParcelFileDescriptor? = try {
        val uri = item.uri
        val path = item.path
        when {
            uri != null -> context.contentResolver.openFileDescriptor(Uri.parse(uri), "r")
            path != null -> ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    override fun partialHash(item: FileItem, chunkBytes: Int): String? {
        val pfd = open(item) ?: return null
        return try {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                val channel = input.channel
                val size = channel.size()
                val digest = MessageDigest.getInstance("SHA-1")
                digest.update(readAt(channel, 0L, minOf(chunkBytes.toLong(), size).toInt()))
                if (size > chunkBytes) {
                    val tailStart = maxOf(chunkBytes.toLong(), size - chunkBytes)
                    digest.update(readAt(channel, tailStart, (size - tailStart).toInt()))
                }
                digest.update(size.toString().toByteArray())
                digest.digest().toHex()
            }
        } catch (e: Exception) {
            null
        }
    }

    override fun fullHash(item: FileItem): String? {
        val pfd = open(item) ?: return null
        return try {
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
                digest.digest().toHex()
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun readAt(channel: FileChannel, position: Long, length: Int): ByteBuffer {
        val buffer = ByteBuffer.allocate(length.coerceAtLeast(0))
        var pos = position
        while (buffer.hasRemaining()) {
            val n = channel.read(buffer, pos)
            if (n <= 0) break
            pos += n
        }
        buffer.flip()
        return buffer
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
