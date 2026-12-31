package com.starreacher.app.notify

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.starreacher.app.R

/**
 * Short sound effects, all swappable by replacing a file in `app/src/main/res/raw/`:
 *
 *  - `sfx_checkpoint.wav`      a set is completed
 *  - `sfx_rest_done.wav`       the rest timer runs out
 *  - `sfx_finish_full.wav`     a workout ends with every planned set done
 *  - `sfx_finish_partial.wav`  a workout ends early / with sets left over
 *
 * All four clips are trimmed of leading/trailing silence and normalised to the same integrated
 * loudness (-16 LUFS, 44.1 kHz stereo), so they sit at an even level with each other. Volume is
 * scaled in code from the SFX volume setting (0-100) on top of that; 0 mutes playback entirely.
 *
 * To change a sound, drop your own audio over the matching file (same name, `.wav`) and rebuild —
 * no code change needed. Keep clips short (a second or two). Loaded once into a [SoundPool] so
 * taps trigger them without MediaPlayer setup lag; `USAGE_GAME` keeps them on the media stream so
 * they obey media volume and can be captured by `scrcpy --audio-source=playback`.
 */
object Sfx {
    private var pool: SoundPool? = null
    private var checkpointId = 0
    private var restDoneId = 0
    private var finishPartialId = 0
    private var finishFullId = 0

    private fun ensure(context: Context): SoundPool {
        pool?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val created = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()
        val app = context.applicationContext
        checkpointId = created.load(app, R.raw.sfx_checkpoint, 1)
        restDoneId = created.load(app, R.raw.sfx_rest_done, 1)
        finishPartialId = created.load(app, R.raw.sfx_finish_partial, 1)
        finishFullId = created.load(app, R.raw.sfx_finish_full, 1)
        pool = created
        return created
    }

    fun preload(context: Context) {
        runCatching { ensure(context) }
    }

    /** Scales the clip by the user's SFX volume (0-100); silent at 0. */
    private fun play(context: Context, soundId: Int, volumePercent: Int) {
        val v = volumePercent.coerceIn(0, 100) / 100f
        if (v <= 0f) return
        runCatching { ensure(context).play(soundId, v, v, 1, 0, 1f) }
    }

    fun playCheckpoint(context: Context, volumePercent: Int = 100) {
        play(context, checkpointId, volumePercent)
    }

    fun playRestDone(context: Context, volumePercent: Int = 100) {
        play(context, restDoneId, volumePercent)
    }

    /** Announcer line for a workout that was ended early or still had sets left over. */
    fun playFinishPartial(context: Context, volumePercent: Int = 100) {
        play(context, finishPartialId, volumePercent)
    }

    /** Announcer line for a workout where every planned set was completed. */
    fun playFinishFull(context: Context, volumePercent: Int = 100) {
        play(context, finishFullId, volumePercent)
    }
}
