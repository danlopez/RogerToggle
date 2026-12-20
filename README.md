# RogerToggle

Switch a Phonak Roger On between Pointing and Automatic, and mute it, from a Wear OS watch.

<p>
  <img src="docs/tile.png" width="220" alt="Watch tile showing Automatic mode with Pointing, Auto and Mute buttons">
  <img src="docs/tile-muted.png" width="220" alt="Watch tile showing the mic muted with an Unmute button">
  <img src="docs/watch-app.png" width="220" alt="Watch app showing Pointing mode">
</p>

I use a Roger On 3 at dinner tables. Changing its mode in the official app means unlocking a phone and tapping through a few screens, which is too slow when someone starts talking from the other side of the table. RogerToggle puts the two modes I use and a mute button one tap away on my wrist.

This is an unofficial project. It is not affiliated with or endorsed by Phonak or Sonova. Use it at your own risk.

## What it does

The watch gets a tile with Pointing, Auto and Mute buttons, two complications (one flips the mode, one mutes and unmutes), and a small app with the same three buttons. A tap vibrates once when it reaches the phone and twice when the phone is out of reach.

The phone app holds the Bluetooth connection to the Roger in a foreground service. It reconnects by itself after the Roger powers off or goes out of range, and it starts again after a reboot.

Everything shown on the phone and the watch is the state the Roger itself reports. A change made in myRogerMic or on the device shows up here too.

## How it works

```
watch tap --(Wear message)--> phone app --(BLE write)--> Roger On
watch UI <--(Wear data item)-- phone app <--(BLE notify)-- Roger On
```

The Roger pairs with the phone through the official myRogerMic app first. RogerToggle then connects to the same bonded device.

The phone is the only thing that talks to the Roger. The watch sends short commands like `/roger/set/POINTING` and `/roger/mute`. The phone writes the matching bytes, waits for the Roger to report its new state, and publishes that state back to the watch as a synced data item. The watch can tell "phone out of reach" apart from "Roger switched off".

## Protocol

These formats come from the official myRogerMic Android app (v1.2.0) and are confirmed against a Roger On 3. The code lives in [`RogerProtocol.kt`](app/src/main/java/io/github/danlopez/rogertoggle/ble/RogerProtocol.kt).

Service `5a791800-0d19-4fd9-87f9-e934aedbce59`. Commands are written without response to `5a792001-…`. Status is read and notified on `5a792000-…`.

| Command | Bytes |
| --- | --- |
| Switch mic mode | `01 <mode> <flags>` |
| Redefine Custom Mode 1 beams | `02 <beams>` |
| Mute mic | `03 <00 or 01>` |
| Mute audio input | `04 <00 or 01>` |
| Set table beams | `05 <beams>` |
| Redefine Custom Mode 2 beams | `07 <beams>` |

Mode ids are 0 Lapel, 1 Table, 2 Pointing, 3 Audio input, 4 Omni, 5 Custom 1, 6 Custom 2, 7 Wide pointing. Switch flags are bit 0 automatic, bit 1 multibeam, bit 2 wide-pointing custom mode, bit 3 voice attenuation, bit 4 standalone auto in MTN.

Automatic is `01 01` with the automatic flag set. Pointing is `01 02` with it clear. The official app sends an unmute (`03 00`) after every mode switch and carries the device's current multibeam and wide-pointing flags into the switch command. RogerToggle does the same.

| Status byte | Meaning |
| --- | --- |
| 0 | Mic mode id |
| 1 | Receivers paired: bit 0 left, bit 1 right |
| 2 | State flags: bit 0 paired, bit 1 in MTN, bit 2 booster, bit 5 device on |
| 3 | Mode params: bit 0 automatic, bit 1 multibeam, bit 2 mic muted, bit 3 audio input muted, bit 7 wide-pointing custom mode |
| 4 | Active beams |

Roger On 4 (model 056-3038) moves the mode params to byte 4, adds a second params byte at 5, and puts active beams at 6. That layout is implemented from the official app and untested on hardware.

## Guessed bytes

The first version of this app was written by an AI coding assistant that guessed the command bytes. Its mode switch looked like it worked. It was writing `02 00` and `02 01`, which redefine the beams of Custom Mode 1. Its mute bytes were ignored by the device.

Every command here is checked against the status the Roger sends back. The phone app has a protocol log that shows each write and each status report in hex.

## Build and install

You need Android Studio (or JDK 21 and the Android SDK), a phone on Android 13 or later, and a Wear OS 3 or later watch paired to it.

```
./gradlew :app:assembleDebug :wear:assembleDebug
adb -s <phone> install app/build/outputs/apk/debug/app-debug.apk
adb -s <watch> install wear/build/outputs/apk/debug/wear-debug.apk
```

Open the phone app once and grant the Bluetooth and notification permissions. Then add the "Roger Mic Controls" tile and the "Roger Mode" and "Roger Mute" complications on the watch.

Set the phone app's battery usage to unrestricted if your phone closes background apps aggressively.

## Tested on

One Roger On 3 (model 056-3032), one Android phone and one Wear OS watch. Reports from other Roger On models are welcome.

## License

Apache License 2.0. See [LICENSE](LICENSE).
