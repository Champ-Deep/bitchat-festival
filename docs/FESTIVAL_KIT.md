# Festival kit (Android)

A small layer on top of bitchat-android for a crowded open-air show. It adds no new
packet types, no new Noise payload types and no new announce fields. Every message it
sends is an ordinary bitchat text message, so iPhone bitchat and stock Android bitchat
read and relay it exactly like any other line.

## What it adds

| Feature | How it travels | iPhone friend sees |
| --- | --- | --- |
| Crew: everyone you starred | each send is a normal Noise private message (0x11 / payload 0x01) to each starred peer in range | a normal DM |
| `/meet <place or here>` | crew DMs, text `📍 MEET: Sound desk @ 12.97160,77.59460 ±8m` | the same line |
| `/pin <place or here>` | public mesh message (0x02), mesh only, refused in location channels | the same line |
| `/sos [note]` | crew DMs, text `🆘 SOS: ... @ lat,lon` | the same line plus their usual DM alert |
| `/crew <text>` and status buttons | crew DMs, text `🎶 STATUS: At the front` | the same line |
| Distance and direction under pins | local only, needs this phone's location | nothing (plain line) |
| Strong vibration on SOS | local only | their normal DM notification |
| Hot or cold finder (`/find`) | local only, reads Bluetooth RSSI of directly connected peers | nothing |
| Spot-me screen (`/spot [text]`) | local only, full-screen colour pulse with your name | nothing |
| Festival kit panel (music note in header, or `/fest`) | local UI that issues the commands above | nothing |

## What must stay byte-compatible with iPhone bitchat

Untouched by this branch, and these must stay that way:

- Outer packet: version 1 or 2, type, TTL, 8-byte timestamp, flags (recipient,
  signature, compressed, route), 2 or 4 byte length, 8-byte sender, optional recipient,
  optional route, payload, optional 64-byte Ed25519 signature, PKCS#7 padding.
- Signing preimage (TTL fixed, originator's wire payload bytes reused).
- Message types 0x01 announce, 0x02 message, 0x03 leave, 0x10 and 0x11 Noise,
  0x20 fragment, 0x21 sync, 0x22 file, 0x29 voice.
- Noise XX handshake and payload types (0x01 private message, 0x02 read, 0x03
  delivered, 0x20 private file, 0x21 peer state).
- Announce TLVs and capability bits. This build advertises nothing new.

iPhone bitchat logs and drops unknown Noise payload types, so any future Android-only
payload must be sent only to peers that advertise a matching capability bit, and must
have a plain-text fallback for everyone else. This branch avoids that entirely.

## Privacy choices

- Coordinates are added only when bitchat's own location switch is on and Android
  location permission is granted. Otherwise pins go out as words only.
- `/pin` refuses to run in a geohash location channel, because those post to internet
  relays. Pins go over Bluetooth mesh only.
- Crew messages are end-to-end encrypted Noise DMs, like any bitchat DM.

## Two-phone test (one Android with this build, one iPhone with App Store bitchat)

1. Both phones: Bluetooth on, bitchat open, same nickname rules as usual. Wait until
   each shows the other in the people list.
2. Android: star the iPhone user. Open the music note panel. Crew should list them.
3. Android: tap "Sound desk". iPhone should get a DM reading `📍 MEET: Sound desk ...`.
4. iPhone: reply in that DM. Android should show the reply in the same DM.
5. Android: switch "send to everyone nearby" on and tap "Main bar". iPhone should see
   the line in the public mesh chat.
6. iPhone: type `📍 MEET: Gate 2 @ 12.97160,77.59460` in public chat. Android should
   show the line with a distance under it (needs Android location on).
7. Android: "I'm lost, send SOS". iPhone gets the SOS DM. On a second Android festival
   phone, the SOS also buzzes hard.
8. Android: open the hot or cold finder and walk away from the iPhone. Bars should drop
   and the row should read "colder".
9. Android: open the spot-me screen. Screen should go to full brightness and pulse.
