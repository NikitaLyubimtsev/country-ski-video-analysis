package com.skicoach.data

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Хранит сессии анализа в filesDir: каждая сессия — отдельная папка
 * с полным JSON и лёгкой мета-записью для списка истории.
 * Видео лежат в filesDir/videos и переживают удаление сессии только
 * вместе с ней.
 */
class SessionStore(context: Context) {

    private val root = File(context.filesDir, "sessions").apply { mkdirs() }
    val videosDir = File(context.filesDir, "videos").apply { mkdirs() }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun newVideoFile(prefix: String): File =
        File(videosDir, "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.mp4")

    fun save(session: Session) {
        val dir = File(root, session.id).apply { mkdirs() }
        writeAtomically(File(dir, "session.json"), json.encodeToString(Session.serializer(), session))
        writeAtomically(File(dir, "meta.json"), json.encodeToString(SessionMeta.serializer(), SessionMeta.from(session)))
    }

    fun load(id: String): Session? {
        val file = File(File(root, id), "session.json")
        if (!file.exists()) return null
        return runCatching { json.decodeFromString(Session.serializer(), file.readText()) }.getOrNull()
    }

    fun listMetas(): List<SessionMeta> {
        val dirs = root.listFiles { file -> file.isDirectory } ?: emptyArray()
        return dirs.mapNotNull { dir ->
            val metaFile = File(dir, "meta.json")
            if (!metaFile.exists()) return@mapNotNull null
            runCatching { json.decodeFromString(SessionMeta.serializer(), metaFile.readText()) }.getOrNull()
        }.sortedByDescending { it.createdAt }
    }

    fun delete(id: String) {
        val session = load(id)
        File(root, id).deleteRecursively()
        session?.videoPath?.let { path ->
            runCatching { File(path).delete() }
        }
    }

    fun deleteAll() {
        root.deleteRecursively()
        videosDir.deleteRecursively()
        root.mkdirs()
        videosDir.mkdirs()
    }

    private fun writeAtomically(target: File, content: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }
}
