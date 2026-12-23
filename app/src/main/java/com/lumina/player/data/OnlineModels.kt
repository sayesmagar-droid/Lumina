package com.lumina.player.data

import android.net.Uri

fun makeOnlineTrack(
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
    uri: String,
    coverUri: String
): Track {
    val uriObj = Uri.parse(uri)
    val coverObj = Uri.parse(coverUri)
    val idStr = "online_${title.hashCode()}_${artist.hashCode()}"
    val ctors = Track::class.java.declaredConstructors.sortedByDescending { it.parameterCount }
    for (c in ctors) {
        try {
            c.isAccessible = true
            val types = c.parameterTypes
            val args = arrayOfNulls<Any>(types.size)
            var uriIndex = 0
            var strIndex = 0
            for (i in types.indices) {
                val t = types[i]
                args[i] = when (t) {
                    Uri::class.java -> {
                        val v = if (uriIndex == 0) uriObj else coverObj
                        uriIndex++
                        v
                    }
                    String::class.java -> {
                        val v = when (strIndex) {
                            0 -> idStr
                            1 -> title
                            2 -> artist
                            3 -> album
                            4 -> uri
                            5 -> coverUri
                            else -> ""
                        }
                        strIndex++
                        v
                    }
                    Long::class.javaPrimitiveType, java.lang.Long::class.java -> durationMs
                    Int::class.javaPrimitiveType, java.lang.Integer::class.java -> durationMs.toInt()
                    Boolean::class.javaPrimitiveType, java.lang.Boolean::class.java -> false
                    Float::class.javaPrimitiveType, java.lang.Float::class.java -> 0f
                    else -> null
                }
            }
            return c.newInstance(*args) as Track
        } catch (_: Throwable) {
        }
    }
    throw IllegalStateException("Cannot construct Track")
}
