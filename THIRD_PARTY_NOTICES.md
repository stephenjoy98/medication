# Third-party notices

MedicRx is licensed under GPL-3.0-or-later (see LICENSE and NOTICE). It includes or links the following.

| Component | Licence | Use |
| --- | --- | --- |
| [app-common](https://github.com/stephenjoy98/app-common) (the owner's shared theme, settings tiles, About parts, apps list, haptics engine and icons; a git submodule) | GPL-3.0-or-later | Shared look of every app by @stephenjoy98 |
| [multihaptic](https://github.com/xfqwdsj/multihaptic) 0.2.2 (core, dsl-utilities, platform-dsl), via app-common | MIT | Vibration patterns (composed primitives with waveform fallbacks) |
| AndroidX: Core, Activity, Lifecycle, CameraX, Room, WorkManager, ExifInterface, Compose (UI, Foundation, Material 3) | Apache-2.0 | App framework, camera, database, interface |
| Kotlin standard library, kotlinx.coroutines | Apache-2.0 | Language runtime |
| ML Kit [barcode scanning](https://developers.google.com/ml-kit/vision/barcode-scanning) and [text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2) (bundled models) | [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms) | Reading barcodes and print, on the phone |
| [Firebase](https://firebase.google.com) Authentication and Cloud Firestore SDKs | Apache-2.0 (SDK); [Firebase Terms of Service](https://firebase.google.com/terms) | Sign-in, the shared product list, and backups from before 0.11.0 |
| AndroidX Credentials, [Google Identity](https://developers.google.com/identity) (googleid), Google Play services auth | Apache-2.0 (Credentials); [Android SDK Licence](https://developer.android.com/studio/terms) | Google's sign-in sheet, and its question whether MedicRx may use its folder in Google Drive |
| [Guava](https://github.com/google/guava) 32.1.3 | Apache-2.0 | Needed by Firestore and CameraX |
| [JoyPixels](https://www.joypixels.com) emoji artwork (Canadian flag, from the `emoji-assets` package) | [JoyPixels Free License](https://www.joypixels.com/licenses/free) | Flag on the About page |
| [Material Symbols / Material Icons](https://github.com/google/material-design-icons) via `@material-design-icons/svg` | Apache-2.0 | Icons (converted to vector drawables) |

Asked over the internet, not included:

| Service | Terms | Use |
| --- | --- | --- |
| [Health Canada Drug Product Database](https://health-products.canada.ca/api/documentation/dpd-documentation-en.html) | [Open Government Licence – Canada](https://open.canada.ca/en/open-government-licence-canada) | Name, ingredient and strength by DIN |
| [UPCitemdb](https://www.upcitemdb.com) | Its free plan | Name, size and picture by barcode number |

Test-only: JUnit 4 (EPL-1.0), org.json (public domain), Firebase's local emulators (`firebase-tools`, MIT).

The app icon is drawn for this app by `tools/make_launcher_icon.py`.

The Apache License 2.0 is available at <https://www.apache.org/licenses/LICENSE-2.0>.
