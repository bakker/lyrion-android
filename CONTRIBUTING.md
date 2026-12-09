# Contributing

Thanks for helping! Bug reports, testing on different devices and cars, translations and code are all welcome.

- **Bugs**: use *Report a bug* in the app, or the bug template on GitHub. Include your LMS version and player models.
- **Ideas**: open a feature request. Pointing at the lms-material feature you miss helps.
- **Code**: open an issue first for anything large. Keep `core` free of Android dependencies so it stays unit-testable. Run `./gradlew :core:test :app:assembleDebug` before sending a pull request.
- **Icons**: use the icon lms-material shows in the same place. `tools/icons/lms_material_icons.py` copies them (lms-material's own SVGs, MIT, and Google's Material Icons, Apache-2.0) into `LmsIcons.kt`; add a name there and rerun it rather than drawing or picking another icon.

By contributing you agree that your contributions are licensed under GPL-3.0-or-later.
