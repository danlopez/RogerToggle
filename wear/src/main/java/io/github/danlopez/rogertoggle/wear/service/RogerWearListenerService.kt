package io.github.danlopez.rogertoggle.wear.service

import io.github.danlopez.rogertoggle.wear.data.WearStateManager
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/** Receives the Roger state the phone publishes and refreshes the watch surfaces. */
class RogerWearListenerService : WearableListenerService() {

    override fun onDataChanged(dataEvents: DataEventBuffer) {
        for (event in dataEvents) {
            if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == WearStateManager.PATH_STATE) {
                WearStateManager.applyPhoneState(this, DataMapItem.fromDataItem(event.dataItem).dataMap, live = true)
            }
        }
    }
}
