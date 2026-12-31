# Launcher

A plain home screen for Android: small icons, a list, a black background and white text. Swipe sideways through the pages; after the last one comes the first.

1. **Home**: the time, your widgets, and the apps you use most.
2. **Calendar**: what's coming up in the calendars on your phone, or a calendar widget if you add one.
3. **To-do**: the lists from my [notes app](https://github.com/Wootsz/cv-website), and the titles of notes.
4. **Claude**: claude.ai, on your own account.

Swipe up for all apps, with search. It needs Android 12 or newer.

## Install

1. On your phone, open <https://raw.githubusercontent.com/Wootsz/wouter-launcher/release/launcher.apk> and install it.
2. Open **Launcher** and tap **Tap to make this your home screen**.
3. When the first update is ready, the home page says so. Tap it and allow the launcher to install apps. You only do this once.
4. For the to-do lists: open the notes app on your phone, **More → Connect launcher**.
5. For Claude: sign in on the Claude page with the email address of your Claude account. That page is claude.ai itself, so it uses your own plan. Signing in with Google or Apple doesn't work inside other apps. With **Menu** there you can also send your questions to the Claude app, or use an API key.

## Use

- **Hold an empty spot** for the menu: choose apps, add widgets, pages, colours, hidden apps, grey icons, updates.
- **Pages**: add pages with their own apps and widgets, move them, or remove them. Only the home page has to stay.
- **Colours**: a few ready-made pairs, or your own background and text colour. Widgets of other apps keep their own colours.
- **Hold an app** to rename, hide or uninstall it. On a page, hold and move it to change the order.
- **Hold a widget** to make it taller or shorter, or to remove it.
- **Clocks**: choose **Add a clock** in the menu of the home page for the time in another place. Tap a clock to remove it.
- **Calendars**, on the calendar page, chooses which ones you see. Until you change one it follows Google Calendar.
- **To-do**: tap the name of a list to open it in the notes app, and **+** to add to that list. **Hide done** hides what you ticked. Swipe the text of an item sideways to remove it; a swipe that starts anywhere else turns the page.

## Change it

There are no libraries and no Gradle, only Java files and a build script. The top of `build.mjs` says what it needs.

```
npm test                              the tests
npm run build                         makes build/release/launcher.apk
npm run build -- --play               makes build/play/launcher.aab for Google Play
npm run release -- "What changed"     tests, builds, and puts a new version on your phone
```

A release goes to the `release` branch here. The launcher looks there when you go to the home screen, at most every 10 minutes, downloads the new version (about 100 KB) and installs it when the screen goes off. GitHub can take 5 minutes to show a new file. **Menu → Check for updates** does it right away.

**Keep a copy of `signing.p12` somewhere safe.** The first build makes it, and it is not in this repository. Android only accepts updates signed with that file; without it you would have to uninstall the launcher and start over. Never publish it.

To try things out in an emulator without the real servers: `npm run build -- --test` and `node test/server.mjs`.

The version for Google Play is the same app without its own updater (`updates/play` instead of `updates/github`), so it can't install anything. Texts and icon for the store are in `store`.
