# Toneshop for Android

Make a ringtone from any song, right on your phone: paste a YouTube, SoundCloud, Spotify or Apple Music link (or pick a
song on your phone), pick the best part, give it a sound, and set it as your ringtone, notification, alarm or a
contact's ringtone.

**Download:** https://toneshop.pratyush-iitb.com/#android (free, Android 10 or later). Toneshop isn't on the Play Store,
because Google doesn't allow apps that get songs from YouTube. It updates itself from this repo's Releases.

Only use songs you have the right to use, and follow the terms of the sites you get them from.

## Build it yourself

Needs JDK 17 and the Android SDK.

```
./gradlew assembleDebug
```

Release builds are signed with the author's own key, so a build of your own installs alongside the official app only
after you uninstall it.

## Licence

GPL-3.0 (see LICENSE). Links are handled by [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor)
(GPL-3.0). There's also a [Mac version](https://toneshop.pratyush-iitb.com/).
