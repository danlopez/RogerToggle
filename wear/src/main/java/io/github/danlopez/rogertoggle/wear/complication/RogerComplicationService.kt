package io.github.danlopez.rogertoggle.wear.complication

import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import io.github.danlopez.rogertoggle.wear.R
import io.github.danlopez.rogertoggle.wear.data.WearState
import io.github.danlopez.rogertoggle.wear.data.WearStateManager

/**
 * Shared by the two complications. Each supplies a label, a description and a
 * tap action; the icon is a mic, struck through while the mic is muted.
 */
abstract class BaseRogerComplicationService : ComplicationDataSourceService() {

    protected abstract val tapActionName: String
    protected abstract fun label(state: WearState): String
    protected abstract fun description(state: WearState): String

    private val previewState =
        WearState(link = WearState.LINK_READY, mode = "Pointing", target = WearState.TARGET_POINTING)

    override fun getPreviewData(type: ComplicationType): ComplicationData? = build(type, previewState)

    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        listener.onComplicationData(build(request.complicationType, WearStateManager.read(this)))
    }

    private fun build(type: ComplicationType, state: WearState): ComplicationData? {
        val description = PlainComplicationText.Builder(description(state)).build()
        val icon = Icon.createWithResource(
            this,
            if (state.ready && state.muted) R.drawable.ic_mic_off else R.drawable.ic_complication
        )
        val tap = RogerComplicationReceiver.tapAction(this, tapActionName)
        return when (type) {
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(PlainComplicationText.Builder(label(state)).build(), description)
                    .setMonochromaticImage(MonochromaticImage.Builder(icon).build())
                    .setTapAction(tap)
                    .build()
            ComplicationType.MONOCHROMATIC_IMAGE ->
                MonochromaticImageComplicationData.Builder(MonochromaticImage.Builder(icon).build(), description)
                    .setTapAction(tap)
                    .build()
            ComplicationType.SMALL_IMAGE ->
                SmallImageComplicationData.Builder(SmallImage.Builder(icon, SmallImageType.ICON).build(), description)
                    .setTapAction(tap)
                    .build()
            else -> null
        }
    }
}

/** Shows the mic mode; a tap flips between Pointing and Automatic. */
class RogerComplicationService : BaseRogerComplicationService() {
    override val tapActionName = RogerComplicationReceiver.ACTION_TOGGLE_MODE
    override fun label(state: WearState) = state.shortLabel
    override fun description(state: WearState) = "Roger mode: ${state.headline}. Tap to switch."
}

/** Shows whether the mic is muted; a tap mutes or unmutes it. */
class RogerMuteComplicationService : BaseRogerComplicationService() {
    override val tapActionName = RogerComplicationReceiver.ACTION_TOGGLE_MUTE
    override fun label(state: WearState) = state.muteLabel
    override fun description(state: WearState) = when {
        !state.ready -> "Roger: ${state.headline}"
        state.muted -> "Roger mic muted. Tap to unmute."
        else -> "Roger mic live. Tap to mute."
    }
}
