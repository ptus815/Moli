package com.ljyh.mei.source.script

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Installs the bundled Qishui source on first launch without depending on the
 * upstream market registry. A completed install (or an explicit removal) is
 * authoritative: the marker prevents reinstalling a source the user removed.
 */
internal object BundledQishuiProvisioner {
    const val QISHUI_ID = "org.moli.qishui"
    private const val ASSET_PATH = "music-sources/qishui.meisource"
    private const val MARKER = ".qishui-bundled-v1"
    private val packageFiles = setOf("manifest.json", "index.js", "LICENSE", "NOTICE")

    fun ensure(context: Context, root: File) {
        val marker = File(root, MARKER)
        if (marker.isFile) return
        val destination = File(root, QISHUI_ID)
        if (destination.exists()) {
            marker.writeText("external")
            return
        }
        val bytes = context.assets.open(ASSET_PATH).use { it.readBytes() }
        val temporary = unpack(root, bytes)
        try {
            check(temporary.renameTo(destination))
            marker.writeText("bundled")
        } finally {
            temporary.deleteRecursively()
        }
    }

    private fun unpack(root: File, bytes: ByteArray): File {
        val temporary = File(root, ".qishui-bundle-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val names = mutableSetOf<String>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    check(!entry.isDirectory && entry.name in packageFiles && names.add(entry.name))
                    val content = zip.readBytes()
                    check(content.size <= 1_048_576)
                    File(temporary, entry.name).writeBytes(content)
                }
            }
            check(names == packageFiles)
            val manifest = PluginManifest.parse(File(temporary, "manifest.json").readText())
            check(manifest.id == QISHUI_ID && manifest.providerId == QISHUI_ID)
            return temporary
        } catch (error: Exception) {
            temporary.deleteRecursively()
            throw error
        }
    }
}
