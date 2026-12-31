# Launcher

A plain home screen for Android: small icons, a list, a black background and white text. Swipe sideways through the pages; after the last one comes the first.

1. **Home**: the time, your widgets, and the apps you use most.
2. **Calendar**: what's coming up in the calendars on your phone, or a calendar widget if you add one.
3. **To-do**: the lists from my [notes app](https://github.com/Wootsz/cv-website), and the titles of notes.
4. **Claude**: a chat.

Swipe up for all apps, with search. It needs Android 12 or newer.

## Install

1. On your phone, open <https://raw.githubusercontent.com/Wootsz/wouter-launcher/release/launcher.apk> and install it.
2. Open **Launcher** and tap **Tap to make this your home screen**.
3. When the first update is ready, the home page says so. Tap it and allow the launcher to install apps. You only do this once.
4. For the to-do lists: open the notes app on your phone, **More → Connect launcher**.
5. Claude works right away: a question you type there opens in the Claude app, on your own Claude account. To get the answers in the launcher itself, make an API key in the [Claude Console](https://platform.claude.com) and enter it on the Claude page. It is paid per use, separately from a Claude subscription. The key is encrypted on the phone and only sent to Anthropic.

## Use

- **Hold an empty spot** for the menu: choose apps, add widgets, pages, colours, hidden apps, grey icons, updates.
- **Pages**: add pages with their own apps and widgets, move them, or remove them. Only the home page has to stay.
- **Colours**: a few ready-made pairs, or your own background and text colour. Widgets of other apps keep their own colours.
- **Hold an app** to rename, hide or uninstall it. On a page, hold and move it to change the order.
- **Hold a widget** to make it taller or shorter, or to remove it.
- On the Claude page, tap **Claude** at the top to change the model or the key.

## Change it

There are no libraries and no Gradle, only Java files and a build script. The top of `build.mjs` says what it needs.

```
npm test                              the tests
npm run build                         makes build/release/launcher.apk
npm run release -- "What changed"     tests, builds, and puts a new version on your phone
```

A release goes to the `release` branch here. The launcher looks there when you go to the home screen, at most every 10 minutes, downloads the new version (about 100 KB) and installs it when the screen goes off. GitHub can take 5 minutes to show a new file. **Menu → Check for updates** does it right away.

**Keep a copy of `signing.p12` somewhere safe.** The first build makes it, and it is not in this repository. Android only accepts updates signed with that file; without it you would have to uninstall the launcher and start over. Never publish it.

To try things out in an emulator without the real servers: `npm run build -- --test` and `node test/server.mjs`.
