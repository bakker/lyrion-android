# LyrAMP helper plugin for Lyrion Music Server

Tracks that LyrAMP plays from the phone's own downloads, without the server, don't reach LMS's
play counts: LMS only counts a play when it streams a track itself, and has no command to record
one afterwards. This small plugin adds that command. The app keeps a list of what it played offline
and sends it when it reaches the server again.

## Install

1. In LMS, open **Settings > Manage Plugins** (lms-material: Server settings > Plugins).
2. At the bottom, under **Additional Repositories**, add:
   `https://github.com/bakker/lyrion-android/releases/download/lms-plugin/repo.xml`
3. Save, then enable **LyrAMP helper** in the list of third-party plugins and restart LMS when asked.

## Command

    lyramp played <track id> <unix time>   → count:<new play count>
    lyramp version ?                       → _version:<plugin version>

It updates the same fields LMS updates when it streams a track: play count +1, and last played
(when the given time is later). Nothing else in LMS changes.

CI builds `LyrAMP.zip` and `repo.xml` from this folder and publishes them as the `lms-plugin`
release on every push to main that changes it.
