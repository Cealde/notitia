# Changelog

## v1.2.7
- Added Minor Details.

## v1.2.6
- Added Minor Details.

## v1.2.5
- Fixed "last N hours are cancelled" and "last hour is cancelled" so they cancel the actual last scheduled periods of that day (instead of nothing or hardcoded period 9), allowing the Final Class Over sound to trigger accurately when classes end early.
- Fixed "first N hours are cancelled" / "1st N hours are cancelled" so they cancel all first N scheduled periods (instead of only period N).
- Added mid-day rollover so "first N hours are cancelled" sent after those hours have already ended today applies to the next day instead of cancelling completed periods.

## v1.2.4
- Added Minor Details.

## v1.2.3
- Added staggered-message linking so follow-up or lead-in fragments sent in quick succession (like "From Sreeja Miss" or "by tomorrow 5pm") automatically attach the missing subject and due date to nearby tasks and messages.
- Updated reminders automatically when a staggered follow-up adds a due date, and kept standalone fragments out of Feed.

## v1.2.2
- Fixed a bug where switching rapidly between Done, Tests, and Assignments in Tasks could briefly flash the wrong tab's card or leave a tab blank.
- Applied the same transition reliability fix to Feed sub-pages.

## v1.2.1
- Limited the What's New / Changelog popup to a comfortable fixed height with scrollable overflow.
- Tightened the vertical gap between the subject pill row and the Source / Done / Dismiss action row in Tasks and Feed.
- Updated Edge Hold to Lift Nav Bar to trigger in 0.35s, align flush with the 7 cm height off the bottom, support swipe-down to drop back immediately, and added an on/off toggle in Preferences.
- Removed continuous long-drag scrubbing from sub-pages in Feed and Tasks (clean single-step swipes remain).
- Updated message and task timestamps to dd MMM hh:mm (respecting 12h/24h preference), showing Today or Yesterday when applicable.
- Shortened the drag portion of the Click Drag vibration style so it feels clearly distinct from Long Drag.

## v1.2.0
- Redesigned Task cards so the subject appears as its own pill, the sent date/time (dd/mm/yy  xx:xx) replaces the 12h pill, and the due date pill sits flush on the same line as Source and Done.
- Added a Time Format setting in Preferences to switch between 24h and 12h (AM/PM), defaulting to your phone's system setting with no extra permissions required.
- Added a Done section in Tasks: marking a task Done shows the green completion highlight, slides it right into Done, and automatically clears completed tasks after 15 days.
- Added long-drag scrubbing across sub-pages in Feed and Tasks using the same sensitivity as the bottom navigation bar.
- Tightened the vertical gap between the two filter pill rows in Feed.
- Added a 0.5-second edge long-hold (about 7 cm up from the bottom on the left or right edge) that brings the bottom navigation bar up to that height and drops it back down automatically under the usual rules.
- Added a Personalize step during first-time setup to pick a theme, biometric/password lock, live class countdown pill, auto vibrate/silent during classes, and class end sound.
- Added a new Click Drag vibration style (one sharp click, short pause, then a sustained drag).
- Removed the old Class End Chime audio file.

## v1.1.9
- Added a What's New / Changelog button in App Updates so you can reopen the release changelog popup anytime.
- Swapped Revecho and Reverbercho sounds and replaced Revecho with the clean short chime for a single class ending (Reverbercho plays when all classes are over).
- Class End now plays a sound only without posting a notification (and old class-end notification channels are cleaned up automatically).
- Made due date pill stacking consistent between Feed and Tasks, placed neatly below the tag and subject row.
- Added a theme-based color indicator (tinted strip, accent bar, and distinct selected pill colors) showing which row is active when double-tapping on Feed.

## v1.1.8
- Added a Final Class Over Sound option under Class End Notification with its own sound picker and on/off toggle, sharing the same Class End settings (including Play in Silent / Vibrate).
- Set the new default sound for regular periods ending to Revecho, and the default sound for all classes over to Reverbercho (longer chime).
- Moved the due date pill in Feed below the category tag and subject pill on each message card.
- Added detection for WhatsApp "Mentioned you" alerts so messages addressed directly to you (like "@you come and meet me at 11:40") are captured as important alerts even when targeted to specific people.

## v1.1.7
- Fixed **WhatsApp message detection** after the smaller download update by protecting notification parsing and listener components and showing live connection status in Permissions.
- Made **Rosy White** truly rosy red/blush instead of blue-tinted.
- Connected remaining red accents (Calendar test dots and Feed active row pill) to follow each theme's colors.
- Added **Class End Notification** with your uploaded default chime, custom sound picker, **Play in Silent / Vibrate** toggle, and a test button.
- Added a **double swipe up** on the bottom navigation bar to lift it twice as high (swiping down still drops it all the way down).

## v1.1.6
- Added **Auto Silent / Vibrate During Classes** in Notifications: automatically switches your phone to Vibrate or Silent during active classes and returns to Sound during breaks, cancelled or free hours, holidays, and after college ends.
- Added **Vibrate When Class Ends** with customizable vibration style (briefly lifts Silent if another class starts immediately, or switches back to Sound on breaks).
- Added a new **3 Tap** vibration style (3 quick small taps) across every vibration selector in Settings.

## v1.1.5
- Cleaned up the What's New popup so raw bold markers no longer show up in release notes.
- Theme buttons now have a crisp stepped pixel diagonal split when Pixel Art Mode is turned on.
- Renamed the Light Vice theme to Pink Vice.

## v1.1.4
- Fixed **Watched WhatsApp Groups** so tapping **Show more** smoothly reveals every group with all Subject and Remove buttons fully visible.
- Added two more themes with diagonal 2-color swatches: **Matcha Cream** (light) and **Synthwave** (dark).
- The **What's New** popup now pulls the real release changelog directly (from GitHub Releases or built-in notes) so every update shows its actual changes even offline.
- Auto-releases on GitHub now automatically populate each release description from `CHANGELOG.md`.

## v1.1.3
- Added two bold new themes: **Light Vice** (sunlit Miami daylight vibe) and **Cyberpunk** (Night City neon yellow & cyan).
- Theme buttons now display their 2 signature colors split diagonally halfway for an instant visual preview.
- Fixed the **Duo Blip** notification sound that stopped playing after the smaller download update.
- Switching into and out of **Pixel Art Mode** now smoothly fades the whole app out and back in without losing your place.
- Long-dragging across a lifted bottom navigation bar no longer drops it automatically (swipe down or pause 1 second to lower it).
- Made the scroll-to-top glide noticeably smoother across Feed, Tasks, and Settings.
- Expanding **Watched WhatsApp Groups** now reveals the remaining groups seamlessly in place while only the **Show more** bar slides out.
- Tapping a new-update notification now shows **"Click to download update"** and starts downloading/installing right away.
- Update checks now run automatically twice a day at **6:00 AM** and **4:30 PM**.

## v1.1.2
- Added two new themes: **Forest Sage** (light) and **Charcoal Gold** (dark).
- Stacked the **Jump to Section** options cleanly so you don't need to scroll sideways, added a dedicated **Notifications** section, and removed the Pixel Art jump button.
- Separated Settings into individual cards (Appearance, Preferences, Notifications, Permissions, Timetable, Profile & Batch, Internet, Updates, and Pixel Art).
- Jumping to a Settings section now scrolls it toward the middle of the screen with a gentle highlight fade.
- Added a smooth slide animation when clicking **Show more** / **Show less** in Watched WhatsApp Groups.
- Swiping up on the bottom bar now lifts it slightly higher.
- Simplified the scroll-to-top button to a sleek icon-only button.
- The **Pixel Art Appearance** toggle switch is now pixelated too, and toggling Pixel Mode on and back off no longer triggers a launcher refresh when leaving the app.
- Added an **Update Notifications** toggle inside App Updates so you can be notified once when a new release is detected (always respects silent/vibrate and default notification sound).

## v1.1.1
- Made the bottom navigation bar long drag slightly more responsive (a little less than half the bar sweeps from one end to the other).
- Added a **Jump to Section** bar right below Watched WhatsApp Groups in Settings so you can jump straight to any setting.
- Added a subtle highlight glow that fades in and out on a Settings card after scrolling to it.
- Watched WhatsApp Groups now shows 2 groups plus a faded preview of the 3rd with a **Show more** button sitting right on the fade.
- Added a floating **Top** button centered above the bottom bar in Feed, Tasks, and Settings when you scroll far down.
- The **Pixel Art Appearance** preview card now uses the pixel font directly and no longer shows the sample drag bar.

## v1.1.0
- Added in-app update downloading and installing with a live progress bar in both the app and notifications.
- Added a **What's New** popup after updating that shows the release highlights right inside the app.
- Dramatically reduced the app download size (from ~15 MB down to ~4 MB).
- Added automated release packaging for future updates.

## v1.0.6
- Switching Pixel Art Mode on or off no longer closes the app (the launcher icon updates next time you leave the app).
- Brought back the smooth elastic trail on the bottom navigation bar highlight with steadier control and less stutter.

## v1.0.5
- Smoother, more predictable long dragging across the bottom navigation bar without jumping between tabs.

## v1.0.4
- Added a **Cut Internet Access** toggle in Settings to turn off all network checks if preferred.
- Added a clearer first-launch privacy screen explaining that everything is processed on your phone, followed by a guided permissions checklist.
- Automatically asks for Live Notifications permission when switching to a live class bar mode or on launch if needed.
