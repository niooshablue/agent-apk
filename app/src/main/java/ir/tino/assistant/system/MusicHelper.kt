package ir.tino.assistant.system

import android.content.ContentUris
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.provider.MediaStore
import kotlin.random.Random

data class AudioTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val uri: Uri
)

/**
 * Plays songs from the device media library with the system media player.
 * Methods that read MediaStore must be called from an IO dispatcher.
 */
class MusicHelper(private val context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    private var player: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    @Volatile
    private var active = false

    private val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST
    )

    fun pickRandom(): AudioTrack? {
        val tracks = loadTracks(MAX_SCAN)
        if (tracks.isEmpty()) return null
        return tracks[Random.nextInt(tracks.size)]
    }

    fun pickLast(): AudioTrack? {
        val musicSelection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND " +
            "${MediaStore.Audio.Media.DURATION} > $MIN_DURATION_MS"
        val latest = queryTracks(
            selection = musicSelection,
            sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC",
            limit = 1
        )
        if (latest.isNotEmpty()) return latest.first()
        return loadTracks(1).firstOrNull()
    }

    private fun loadTracks(limit: Int): List<AudioTrack> {
        val musicSelection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND " +
            "${MediaStore.Audio.Media.DURATION} > $MIN_DURATION_MS"
        val allAudioSelection = "${MediaStore.Audio.Media.DURATION} > $MIN_DURATION_MS"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        val music = queryTracks(musicSelection, sortOrder, limit)
        if (music.isNotEmpty()) return music
        return queryTracks(allAudioSelection, sortOrder, limit)
    }

    private fun queryTracks(selection: String, sortOrder: String, limit: Int): List<AudioTrack> {
        val result = ArrayList<AudioTrack>()
        runCatching {
            val cursor = appContext.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            ) ?: return@runCatching
            cursor.use { c ->
                val idIndex = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleIndex = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIndex = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                while (c.moveToNext() && result.size < limit) {
                    val id = c.getLong(idIndex)
                    val title = c.getString(titleIndex)?.trim().orEmpty().ifBlank { "آهنگ" }
                    val rawArtist = c.getString(artistIndex)?.trim().orEmpty()
                    val artist = if (rawArtist.isBlank() || rawArtist.equals("<unknown>", ignoreCase = true)) {
                        ""
                    } else {
                        rawArtist
                    }
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    result.add(AudioTrack(id = id, title = title, artist = artist, uri = uri))
                }
            }
        }
        return result
    }

    fun play(track: AudioTrack): String? {
        stop()
        val mp = MediaPlayer()
        synchronized(this) {
            player = mp
            active = true
        }
        return try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(appContext, track.uri)
            mp.setOnCompletionListener { completed ->
                synchronized(this@MusicHelper) {
                    if (player === completed) {
                        player = null
                        active = false
                        runCatching { completed.release() }
                    }
                }
                abandonFocus()
            }
            mp.setOnErrorListener { failed, _, _ ->
                synchronized(this@MusicHelper) {
                    if (player === failed) {
                        player = null
                        active = false
                        runCatching { failed.release() }
                    }
                }
                abandonFocus()
                true
            }
            requestFocus()
            mp.prepare()
            mp.start()
            null
        } catch (error: Exception) {
            synchronized(this) {
                if (player === mp) {
                    player = null
                    active = false
                }
            }
            runCatching { mp.release() }
            abandonFocus()
            "پخش این آهنگ ممکن نشد. ممکن است فایل آهنگ در دسترس نباشد."
        }
    }

    fun stop(): Boolean {
        val current: MediaPlayer?
        val wasActive: Boolean
        synchronized(this) {
            current = player
            wasActive = active
            player = null
            active = false
        }
        if (current != null) {
            runCatching { current.stop() }
            runCatching { current.release() }
        }
        abandonFocus()
        return wasActive
    }

    fun isPlaying(): Boolean {
        return synchronized(this) {
            player?.let { runCatching { it.isPlaying }.getOrDefault(false) } == true
        }
    }

    private fun requestFocus() {
        val manager = audioManager ?: return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                ) {
                    stop()
                }
            }
            .build()
        focusRequest = request
        runCatching { manager.requestAudioFocus(request) }
    }

    private fun abandonFocus() {
        val request = focusRequest ?: return
        focusRequest = null
        runCatching { audioManager?.abandonAudioFocusRequest(request) }
    }

    companion object {
        private const val MIN_DURATION_MS = 5000L
        private const val MAX_SCAN = 3000
    }
}
