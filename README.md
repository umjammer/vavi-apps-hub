[![Release](https://jitpack.io/v/umjammer/vavi-apps-hub.svg)](https://jitpack.io/#umjammer/vavi-apps-hub)
[![Java CI](https://github.com/umjammer/vavi-apps-hub/actions/workflows/maven.yml/badge.svg)](https://github.com/umjammer/vavi-apps-hub/actions/workflows/maven.yml)
[![CodeQL](https://github.com/umjammer/vavi-apps-hub/actions/workflows/codeql.yml/badge.svg)](https://github.com/umjammer/vavi-apps-hub/actions/workflows/codeql.yml)
![Java](https://img.shields.io/badge/Java-17-b07219)

# vavi-apps-hub

<img alt="logo" src="src/test/resources/duke_hub.png" width="160" />

🌐 hub for plugins that controls a computer 

### plugins

 * remote notificator
 * remote trackpad (wip)
 * ✏️ iPad + Apple Pencil tablet emulator (pressure, tilt) for GIMP, Photoshop, etc.
 * 🏅 gamepad binder (Minecraft, MuseScore3)
 * hand gesture recognizer (tbd)
 * mini keyboard controller (hosting AU change instrument)
 * 🦶 foot switch midi filter (EWI double stops, pluggable filters)

## Install

 * [maven](https://jitpack.io/#umjammer/vavi-apps-hub)

### Build Hub.app

```shell
$ mvn clean package
$ ls target/Hub
Hub.app
```

### System Settings

 - Privacy & Security:
   - Accessibility: Click + and add Hub.app (ensure the toggle is ON).
   - Input Monitoring: Click + and add Hub.app (ensure the toggle is ON).

## Usage

### server

```shell
 $ git clone https://github.com/umjammer/vavi-apps-hub
 $ mvn package
 $ open -a target/Hub/Hub.app
```

### client

#### notificator

```shell
 curl "http://your_destination:60080/notification/notify?message=your_message&title=your_title&from=your_source" 
```

#### remote trackpad

 * accsess `http://localhost:60080/`

#### tablet emulator (iPad + Apple Pencil)

 * open `http://your_mac.local:60080/tablet.html` with Safari on the iPad (same LAN), "Add to Home Screen" for full screen
 * the pen is posted as a macOS tablet device (pressure, tilt) system wide, no app plugin needed
   * GIMP: Edit → Input Devices → set the pen device mode to "Screen", use "Dynamics" (e.g. Pressure Size) on brushes
   * Photoshop: enable pen pressure on brush settings
 * the whole iPad surface maps to the main screen (aspect kept), change it by `-Dvavi.apps.hub.tablet.area=x,y,w,h` (points), `-Dvavi.apps.hub.tablet.keepAspect=false`
 * toolbar: pressure curve, `R-click` (next stroke is a right button), `finger` (accept finger too), `ink` (local preview)

#### foot switch midi filter

 * midi in (e.g. EWI) → filters (enabled while the foot switch is down) → midi out (e.g. IAC Bus 1)
 * the default filter `doubleStop` adds a violin like double stop to the played note (also to the sounding note when the switch is pressed)
 * `local.properties`
   ```properties
   # foot switch (PCsensor FootSwitch)
   mid3=0x3553
   pid3=0xb001
   footswitch.midi.in=EWI
   footswitch.midi.out=IAC Bus 1
   # comma separated, pluggable by META-INF/services/vavi.apps.hub.midi.MidiFilter
   footswitch.filters=doubleStop
   # momentary or toggle
   footswitch.mode=momentary
   # initial on/off, also switchable by the tray menu "🦶 Foot Switch"
   footswitch.enabled=true
   footswitch.doubleStop.key=C
   # major, minor, harmonicMinor
   footswitch.doubleStop.scale=major
   # diatonic interval, -3: a third below, 6: a sixth above, ...
   footswitch.doubleStop.interval=-3
   # fixed semitones instead of diatonic
   #footswitch.doubleStop.semitones=-4
   # the right (2nd) pedal, 3: a third above
   footswitch.doubleStop.interval2=3
   #footswitch.doubleStop.semitones2=4
   # SWAM "Transpose" (e.g. 12 for an EWI), the violin range G3..F7 is checked after it
   footswitch.doubleStop.transpose=0
   # hid key codes of pedals, left, right (PCsensor FootSwitch 2 pedals: F18, F19)
   footswitch.pedals=0x6d,0x6e
   # an empty hid report within this time after a key report is ignored (a pedal sending a key tap on press), 0 disables
   footswitch.tapIgnoreMs=100
   # C of SWAM "KS Octave" (Advanced → MIDI, or search "KS Octave"): C-1=12, C0=24, C1=36, C2=48 (SWAM: Middle C = C3), -1 disables key switches
   footswitch.doubleStop.ks.base=24
   # SWAM "Bow Polyphony" while the switch is on: doubleHold (B+D#), double (B+D), auto (B+E)
   footswitch.doubleStop.polyphony=doubleHold
   # SWAM "Bow Polyphony" while the switch is off: monoStringCrossing (B+C), monoPolyRelease (B+C#), blank: not changed
   footswitch.doubleStop.monophony=monoStringCrossing
   ```
 * tray menu: "🦶 Foot Switch" on/off, "Left pedal: ..." / "Right pedal: ..." submenus select the interval
   (2nd ... octave, below/above) while playing, it is not saved to `local.properties`
 * two pedals: left = lower harmony (`interval`), right = higher harmony (`interval2`), the last pressed one is active.
   the pedal sends no key at release, so when both are held, a release is applied to the first pressed one
 * SWAM Violin is monophonic ("Mono String Crossing") by default, overlapping notes are just legato.
   `doubleStop` switches SWAM's "Bow Polyphony" by key switches (hold B + press D#/C) when the pedal goes on/off.
   SWAM's "KS Octave" and "KS MIDI Channel" must accept them (the channel of the last played note is used)
 * the pedal key is also typed to the front most app, set the pedal to a harmless key (e.g. F18) by the vendor's tool
 * sleep mode: filters are switched off when the hub sleeps, a press while sleeping only wakes the hub up (midi is always passed through)

#### gamepad binder

* let Minecraft or MuseScore3 most front
* sleep mode: pressing a button or moving a stick wakes the hub up, keys held by the gamepad are released when the hub sleeps
* usb devices are scanned every 5 sec by `-Dvavi.games.input.hid4java.scanInterval=5000` (ms), so a reconnection takes up to 5 sec to be noticed

## References

 * desktop notification
   * https://github.com/sshtools/two-slices
 * REST
   * server
     * [vavi-speech-rpc](https://github.com/umjammer/vavi-speech-rpc) 
 * WebSocket
   * server
     * [vavi-apps-webhook](https://github.com/umjammer/vavi-apps-webhook)
 * WebTransport
   * [netty](https://netty.io/)
   * jetty
 * apple pencil
   * https://github.com/shuding/apple-pencil-safari-api-test
   * CGEventTypes.h (kCGEventMouseSubtypeTabletPoint, kCGEventTabletProximity)

## TODO

 * ~~hub for notification center over inet~~
 * ~~hub for remote mouse input~~ -> this websocket server (done)
   * ~~touchpad (wip)~~
   * native like `vavi-sound-padiolin`
 * ~~apple remote event?~~ -> this rest server (done)
 * ~~coexistence websocket and jersey on jetty~~ see [Main.java](src/main/java/vavi/apps/hub/Main.java)
 * gamepad configuration, dsl?, json?
 * ~~gamepad reconnection~~
 * ~~sleep mode~~
 * foot switch
   * auto bow-polyphony "double/hold" ... "footswitch.doubleStop.polyphony" works?

---

<sub>icon by <a href="https://www.silhouette-illust.com/illust/49214">silhouette illust</a>, image drawn by nano banana</sub>
