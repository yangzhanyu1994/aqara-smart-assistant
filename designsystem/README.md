# V3 Compose primitives (M2 integration)

These source files are deliberately not yet wired into the M1 build. Add an Android
library module with package namespace `com.aqaraassistant.designsystem`, Android
13+ (API 33), Kotlin with the Compose compiler plugin, and the project's Compose
BOM, Foundation, UI, and Material 3 dependencies. This directory has no runtime
Figma, network, asset or device-data dependency.

- `GlassCard`: dark-room chrome using the V3 white 13% fill and 31% border.
  Use `V3Glass.RoomScrim` (#10151B at 33%) on the room background as needed.
  A gradient simulates the source's 9 px backdrop blur; it does not actually
  sample or blur pixels behind a surface. The 6 dp elevation/tinted Android
  shadow approximates, rather than reproduces, the Figma 0/6/18 shadow.
  Provide app-level MaterialTheme typography with a packaged, licensed Noto Sans SC
  font if required; these primitives do not download or bundle fonts.
- `V3BottomNavigation`: three controlled tabs. Supply decorative icon vectors
  (no separate spoken label) and localized string resources for shipped locales.
  If your Scaffold installs insets centrally, avoid double-applying navigation
  bar padding. Test tab order, selection announcements, and large fonts with TalkBack.
- `V3Orb`: decorative, starts as static. Set `Animated` only for visible interactive
  surfaces when motion and the GPU budget allow; choose `Static` for reduced
  motion, battery saving or unsupported rendering and `HighContrast` for
  high contrast. Runtime shader creation errors fall back to a static orb.
  The orb is not a status label: expose active/listening/errors separately as
  accessible text. Stop animation by leaving composition or changing mode.

Before release: compile with the actual dependency versions; inspect all
three modes on API 33+ hardware; verify contrast over bright room imagery,
font scaling, system insets, and frame time on low-end hardware.
