# Play graphics provenance

- app-icon-512.png: exact copy of design/play-store-icon-512.png; verified 512x512 RGB PNG.
- feature-graphic-1024x500.png: promotional illustration made with the built-in imagegen tool using the existing
  icon as the robot identity reference. Source returned 1794x876 and was normalized with Lanczos to exactly
  1024x500 RGB PNG. This is a feature graphic, not a screenshot.
- Four requested screenshots are BLOCKED and are not included. PixelCopy timed out; native Canvas produced only
  incomplete navigation content; the current-clock experiment stalled and was interrupted. Rejected renders are
  kept only under ignored dist/step12/rejected-captures, not presented as screenshots. Capture home idle, listening,
  confirmation and memory on a working screenshot renderer or emulator/device before publication.

Feature-generation prompt (built-in mode):

> Use case: ads-marketing. Create a polished Google Play feature graphic for HeySahu, exactly 1024 by 500 pixels
> (wide landscape 2.048:1). Reference image: established robot brand identity, preserve its cream-white rounded robot
> head, black glossy visor, cyan smiling eyes and little smile, cyan side lights. Dark charcoal/navy background #0B1117,
> restrained cyan-white glow. Robot placed on the right, no phone frames or app UI. On the left large clean round
> Nunito-style white text exactly 'HeySahu', and a smaller line exactly 'Your voice companion'. Plenty of negative space,
> very legible at thumbnail size. No other text, no badges, no claims of fully offline AI, no store logo, no watermark.
> This is a promotional illustration, not an app screenshot. Keep all text and robot within safe margins.
> Output the exact requested 1024x500 canvas.

The attempted screenshot fixture uses the production SahuTheme and CoreContent, with synthetic idle/listening state, a message
confirmation for Demo Contact, and consent-style sample memories about morning walks and tea without sugar.
It runs Robolectric API 35 native graphics at w412dp-h892dp-420dpi. It does not run microphone, cloud requests or native inference.
Any successful captures are screenshot-test renders, not installed-release screenshots or installation/launch verification.

The attempted fixture is preserved as tools/release/PlayScreenshotsTest.kt.attempt for diagnosis, outside the
production unit-test source set. It is not counted as successful automated verification and does not run in the
93-test production suite. Its test-only Compose libraries were removed from the final build configuration.
