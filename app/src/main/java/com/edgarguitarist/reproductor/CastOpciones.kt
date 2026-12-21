package com.edgarguitarist.reproductor

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider

/** Receptor por defecto de Google (reproduce url de video/audio sin app propia en la tele). Lo lee el manifiesto. */
class CastOpciones : OptionsProvider {
    override fun getCastOptions(ctx: Context): CastOptions =
        CastOptions.Builder().setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID).build()

    override fun getAdditionalSessionProviders(ctx: Context): List<SessionProvider>? = null
}

/** El conversor de Media3 descarta los subtítulos: aquí se agregan como pistas de texto, con la elegida activa. */
@OptIn(UnstableApi::class)
class ConversorCast : MediaItemConverter {
    private val base = DefaultMediaItemConverter()

    override fun toMediaItem(item: MediaQueueItem): MediaItem = base.toMediaItem(item)

    override fun toMediaQueueItem(item: MediaItem): MediaQueueItem {
        val q = base.toMediaQueueItem(item)
        val subs = item.localConfiguration?.subtitleConfigurations.orEmpty()
        val m = q.media
        if (subs.isEmpty() || m == null) return q
        val pistas = subs.mapIndexed { i, s ->
            MediaTrack.Builder(i + 1L, MediaTrack.TYPE_TEXT).setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(s.uri.toString()).setContentType("text/vtt")
                .setName(s.label).setLanguage(s.language ?: "es").build() // el idioma es obligatorio en este tipo de pista
        }
        val info = MediaInfo.Builder(m.contentId.orEmpty()).setStreamType(m.streamType).setContentType(m.contentType.orEmpty())
            .setContentUrl(m.contentUrl.orEmpty()).setMetadata(m.metadata).setCustomData(m.customData).setMediaTracks(pistas).build()
        val activas = subs.indices.filter { subs[it].selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 }.map { it + 1L }
        return MediaQueueItem.Builder(info).setActiveTrackIds(activas.toLongArray()).build()
    }
}
