<img src="assets/logo.svg" width="64" height="64" alt="">

# SearchUP

A search-first, private Android browser.

<p>
<img src="assets/screenshots/page.png" width="30%" alt="">
<img src="assets/screenshots/tabs.png" width="30%" alt="">
<img src="assets/screenshots/bookmarks.png" width="30%" alt="">
</p>

## Run

Needs JDK 21 and the Android SDK (platform 37). The app runs on Android 12 and later.

    ./gradlew :app:installDebug        # build and install on a connected phone
    ./gradlew :app:testDebugUnitTest   # unit tests

    ./gradlew :app:assembleRelease     # the build to use day to day: much smoother than the debug one

The release build is signed with the debug key so it installs straight away. Use your own key before publishing.

## Layout

- `core/` plain Kotlin: data model, address parsing, link cleaning, filter lists, summary parsing, bookmark import
- `web/` `Browser` owns all state and tabs, `Page` is one live web view, `Blocker` keeps the filter lists fresh
- `ui/` Compose screens; `Main.kt` puts them together, `Marks.kt` is the bookmarks that lie underneath
- `assets/js/` scripts run in pages. There is deliberately no JavaScript bridge: the app only calls into pages, never the other way round, and treats what comes back as untrusted

## Computers

`extension/` is a Chrome and Firefox extension that swaps tabs with the app over the local network, with no server in between. `web/Desk.kt` answers it, only while the app is on screen; `core/Wire.kt` and `extension/link.js` hold the two halves of the pairing and encryption and have to change together. Both browsers run the same files; Firefox has its own `extension-firefox/manifest.json`. For a new version, raise `version` in both manifests, run `./pack-extensions.sh` and upload the zips from `build/extensions/` at the [Chrome Web Store](https://chrome.google.com/webstore/devconsole) and [Firefox Add-ons](https://addons.mozilla.org/developers/). The app's email button has the store links (`Desk.CHROME`, `Desk.FIREFOX`), and the app also carries the Chrome version to install by hand. To try it, open `chrome://extensions`, turn on Developer mode, click Load unpacked and pick `extension/`. In Firefox, open `about:debugging`, This Firefox, Load Temporary Add-on, and pick the Firefox zip.

## Updates

The app looks for newer versions in [SearchUp-Browser](https://github.com/Deli5150/SearchUp-Browser), a public repository with the built app, its website (`docs/`) and a copy of this source (`source/`), and offers them above the search button on the tabs screen. `web/Updater.kt` downloads one when asked, checks it and passes it to Android to install.

The repository was called `mobile-browser-releases` until 0.12-beta3. Older versions still ask for that address and GitHub passes them on, but only as long as no repository with the old name is made.

To publish a version, raise `versionCode` and `versionName` in `app/build.gradle.kts`, then:

    ./release.sh "What's new, in a line or two"          # everyone
    ./release.sh --beta "What's new, in a line or two"   # only phones with Settings > Beta Updates on

A beta is named like `0.12-beta1`, a full release like `0.12`. `versionCode` goes up by one for every build of either kind, because Android never goes back to a lower one. Phones on a beta move on to the next full release by themselves.

Android only accepts an update signed with the same key as the version already installed. For now that is this computer's debug key, `~/.android/debug.keystore`: keep a copy of it, and build releases with it.

## Bottom buttons

Settings > Bottom Buttons has two looks. Minimal is a round search button with the others beside it. Compact (`ui/Compact.kt`) is one panel, with the address box on top and the buttons in a row below.

With a controller connected and the phone on its side, the buttons fold into the site's name. Tap it to bring them back; they fold away again after five seconds. Settings > Bottom Buttons turns this off.

## Bookmarks from Chrome

Chrome on a phone can't export its bookmarks, and Google's export (Takeout) only has those kept in the account. So `web/Copier.kt` is an accessibility service that goes through Chrome's own bookmark screens and reads each name, address and folder. Android keeps it to Chrome (`res/xml/copier.xml`). It only runs when someone has just asked for it, and turns its own permission off afterwards. It finds things by Chrome's view ids. History and other Chrome pages use the same list, so `web/ChromeBookmarkScreen.kt` makes sure it is the bookmarks that are on screen. Delete is in the same menu as Edit, so it taps nothing it can't tell for certain is Edit. Whatever Chrome puts in the way is closed with a step back, a bookmark is tried three times, and after an interruption it finds its way back to the folder it was in. What still can't be read is counted, and `Copier.report` says where it got stuck, without names or addresses. If Chrome changes its screens, this is what breaks; the files from Google or any browser (`core/Bookmarks.kt`) still work.

## Other apps

`core/Kin.kt` and `Browser.findKin`. A button for another app only shows when that app is installed and answers to what it would be sent, and never in private tabs. GitStore (1.0.2 and up) is sent `com.deltaapps.gitstore.action.FOLLOW` with the repository's link; it follows the repository and opens its page.

## Controller

With a game controller connected, a tag on the right edge of the screen says who has it: a mouse for Browse, a gamepad for Gamepad (XInput), where the page gets everything. Tap it to change over, or hold Start and Select together for a moment.

In Browse (`web/Pointer.kt`) the right stick moves a pointer and the left one scrolls. R2 or A clicks, L2 is a right click, B goes back (but never out of the app), X opens the search box, Y the bookmarks, L1 and R1 change tabs, and the D-pad plays, skips and fills the screen. Settings > Controller changes all of it. Clicks are sent as touches, and a right click as a long press. The on-screen keyboard belongs to another app, so the pointer can't reach it.

## Summaries

Pinching a page folds it into a summary. It is written by whichever of these is chosen in Settings > Summarize:

- An offline model, downloaded once from Hugging Face: Qwen3.5 2B (2.0 GB, for phones with 8 GB of memory) or Qwen3.5 0.8B (790 MB, 6 GB of memory). Both are free under Apache 2.0. 64-bit phones only.
- Gemini Nano (through ML Kit), on phones that have it.
- Your own AI: Claude, OpenAI, Gemini, Kimi, OpenRouter, or any server with an OpenAI-style API, with your own key.
- No model: the app quotes the page's key sentences.

Page text stays on the phone with all but your own AI, which is sent the page's text and your question. Private tabs never use it. The key is encrypted with one held by the Android Keystore (`web/OwnModel.kt`), isn't synced or backed up, and only goes to its own service; without encryption it goes to nothing but a computer on your own network. Requests and replies are put together and read in `core/Own.kt`. Claude is asked over plain HTTPS as well, since one small client covers every service; `fallbacks` lets it pass a page it declines to another Claude model.

The offline models are listed in `core/Offline.kt`, each pinned to one revision and checksum. They run through Google's LiteRT-LM in a process of their own (`web/ModelService.kt`), on the graphics chip where that works and on the processor elsewhere. A small model can't lay out a whole page at once, so `Summarizer.inParts` has it read up to three stretches, one simple request at a time.

Below a summary, or from Ask About This Page in the page menu, you can ask questions about the page. They're answered the same way.

## Tablets and foldables

Windows at least 600 dp wide and 480 dp high can show the open tabs beside the page (`ui/Wide.kt`). They do so by themselves from 840 dp, and below that once switched on. The choice stays on that device and isn't synced.

## Translation

Uses Google's ML Kit. Page text is translated on the phone; language files (about 30 MB each) come from Google on first use, and ML Kit reports usage figures to Google, but not the page text. It isn't started until someone translates or opens the downloaded languages list.

Builds are split by processor type. Most phones need the `arm64-v8a` APK.

## Font

Inter, under the SIL Open Font License (`licenses/Inter-OFL.txt`).

## Name

The name is in `res/values/strings.xml`, `extension/manifest.json`, `extension-firefox/manifest.json` and a few texts; the logo in `assets/logo.svg`, `res/drawable/ic_*.xml` and `extension/icons/`. Some older names stay on purpose, because changing them breaks what people already have: the application ID `app.mobilebrowser` (updates), and the `mobile-browser pairing` and `mobile-browser link` texts in `Wire.kt` and `link.js` (paired computers).

## Links that open the app

`mbrowser://new`, `mbrowser://private`, `mbrowser://open?url=…`, `mbrowser://search?q=…`

## Google sync

Settings > Sync & Backup. Settings, bookmarks, pins, site search shortcuts and per-site choices live in one file in the app's hidden folder of the user's own Google Drive (`drive.appdata`, which reaches nothing else in there). `core/Merge.kt` (and `core/MergeMarks.kt` for bookmarks) brings changes from several phones together, `web/Drive.kt` talks to Drive, `web/Sync.kt` decides when. Google isn't contacted before someone signs in.

Google only lets apps in that are registered. SearchUP is, in production since December 25, 2026: anyone with a Google account can sign in. `drive.appdata` isn't a sensitive scope, so Google doesn't have to review the app. The branding isn't verified, so Google may leave the app's name off its sign-in screen. How it was done, at console.cloud.google.com:

1. Make a project and enable the **Google Drive API**.
2. Set up the consent screen (name SearchUP, audience External), add the scope `.../auth/drive.appdata`, and publish it, or list yourself as a test user. Publishing needs a public home page and privacy policy: `assets/site/`. They are at https://deli5150.github.io/SearchUp-Browser/, served from `docs/` in the releases repository. After changing `assets/site/`, copy it there.
3. Create an OAuth client of type **Android**: package `app.mobilebrowser`, and the SHA-1 of the key the app is signed with (`keytool -list -v -keystore ~/.android/debug.keystore -storepass android`).

Nothing has to be copied into the app. A different signing key needs its own client. To try sync without Google, build with `-PsyncTest=http://10.0.2.2:PORT` and run a stand-in for Drive there; release builds leave that empty.

## Installed sites

Install App, in the menu behind the search button, puts a website on the home screen as an app of its own. `core/Install.kt` reads the site's web manifest (name, icon, start page, scope), `web/Installed.kt` draws the icon and asks the home screen for a place, and `SiteActivity` with `ui/Site.kt` is the window it opens in. The pinned shortcut holds everything there is to know about it, so nothing is left behind when the icon is removed. Sites outside the scope open under a bar that names them; pinching the page opens a small menu. Sign-ins and per-site choices are shared with the browser. Not there: a place in the app list and web notifications, because Android's WebView offers neither.

## Not built yet

Sync of history between devices, passkeys, extra widgets, background play with the screen off, and saving videos that are streamed in pieces (HLS, DASH).

## Pictures and downloads

Holding a link, picture or video opens the menu in `ui/Held.kt`. `assets/js/hold.js` finds pictures and videos that lie under something else. `web/Grabber.kt` fetches them: from the address itself (`data:`), from the server with the page's cookies and referrer, or, failing that, through the page (`take.js`). `blobs.js` keeps files a page makes itself within reach after the page has let go of them. Other downloads go through Android's download service, with the page as a second try. Show Text uses ML Kit's Latin text recognition, a part of Google Play services that is fetched on first use. Look Up uploads the picture to Google Lens.
