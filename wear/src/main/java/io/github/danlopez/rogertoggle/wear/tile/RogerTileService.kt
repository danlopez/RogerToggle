package io.github.danlopez.rogertoggle.wear.tile

import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import io.github.danlopez.rogertoggle.wear.data.PhoneCommands
import io.github.danlopez.rogertoggle.wear.data.WearState
import io.github.danlopez.rogertoggle.wear.data.WearStateManager
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Tile with Pointing, Auto and Mute buttons. A tap reloads the tile with the
 * button's id; the command is sent from here and the tile redraws again when
 * the phone reports the Roger's new state.
 */
class RogerTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        when (requestParams.currentState.lastClickableId) {
            ID_POINTING -> PhoneCommands.sendAsync(this, PhoneCommands.SET_POINTING)
            ID_AUTOMATIC -> PhoneCommands.sendAsync(this, PhoneCommands.SET_AUTOMATIC)
            ID_MUTE -> PhoneCommands.sendAsync(this, PhoneCommands.TOGGLE_MUTE)
        }

        val layout = LayoutElementBuilders.Layout.Builder()
            .setRoot(buildRoot(WearStateManager.read(this)))
            .build()
        val tile = TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout.root!!))
            .build()
        return Futures.immediateFuture(tile)
    }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest
    ): ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())

    private fun buildRoot(state: WearState): LayoutElementBuilders.LayoutElement {
        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(text(state.headline, 15f, if (state.ready) COLOR_TEXT else COLOR_WARNING, bold = true))
            .addContent(
                text(
                    when {
                        !state.ready -> "Tap to retry"
                        state.muted -> "Mic muted"
                        else -> "Mic live"
                    },
                    12f,
                    if (state.ready && state.muted) COLOR_WARNING else COLOR_DIM
                )
            )
            .addContent(spacer(height = 8f))
            .addContent(
                LayoutElementBuilders.Row.Builder()
                    .addContent(
                        button("Pointing", ID_POINTING, 72f, state.ready && state.target == WearState.TARGET_POINTING)
                    )
                    .addContent(spacer(width = 6f))
                    .addContent(
                        button("Auto", ID_AUTOMATIC, 72f, state.ready && state.target == WearState.TARGET_AUTOMATIC)
                    )
                    .build()
            )
            .addContent(spacer(height = 6f))
            .addContent(
                button(
                    if (state.ready && state.muted) "Unmute" else "Mute",
                    ID_MUTE, 150f, selected = false, warning = state.ready && state.muted
                )
            )
            .build()

        return LayoutElementBuilders.Box.Builder()
            .setWidth(expand())
            .setHeight(expand())
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .addContent(column)
            .build()
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setWeight(
                        if (bold) LayoutElementBuilders.FONT_WEIGHT_BOLD else LayoutElementBuilders.FONT_WEIGHT_NORMAL
                    )
                    .build()
            )
            .build()

    private fun spacer(width: Float = 0f, height: Float = 0f) =
        LayoutElementBuilders.Spacer.Builder().setWidth(dp(width)).setHeight(dp(height)).build()

    private fun button(
        label: String,
        id: String,
        width: Float,
        selected: Boolean,
        warning: Boolean = false
    ): LayoutElementBuilders.LayoutElement {
        val background = when {
            warning -> COLOR_WARNING_FILL
            selected -> COLOR_SELECTED
            else -> COLOR_BUTTON
        }
        return LayoutElementBuilders.Box.Builder()
            .setWidth(dp(width))
            .setHeight(dp(44f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_CENTER)
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId(id)
                            .setOnClick(ActionBuilders.LoadAction.Builder().build())
                            .build()
                    )
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(background))
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(22f)).build())
                            .build()
                    )
                    .build()
            )
            .addContent(text(label, 13f, COLOR_TEXT, bold = selected || warning))
            .build()
    }

    companion object {
        private const val RESOURCES_VERSION = "2"
        private const val ID_POINTING = "set_pointing"
        private const val ID_AUTOMATIC = "set_automatic"
        private const val ID_MUTE = "toggle_mute"

        private const val COLOR_TEXT = 0xFFFFFFFF.toInt()
        private const val COLOR_DIM = 0xFFB0B8C0.toInt()
        private const val COLOR_WARNING = 0xFFFF8A80.toInt()
        private const val COLOR_WARNING_FILL = 0xFFB3261E.toInt()
        private const val COLOR_SELECTED = 0xFF00639B.toInt()
        private const val COLOR_BUTTON = 0xFF303438.toInt()
    }
}
