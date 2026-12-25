# Font attribution

- `space_grotesk.ttf`: [Space Grotesk](https://github.com/floriankarsten/space-grotesk) by The
  Space Grotesk Project Authors, via [Google Fonts](https://github.com/google/fonts/tree/main/ofl/spacegrotesk).
  Used unmodified. A single variable-weight file (Light through Bold); see `AtomFontFamily` in
  `com.atom.app.ui.GlassTheme` for how each weight is selected from it. Body text everywhere.
- `poiret_one.ttf`: [Poiret One](https://github.com/alexeiva/poiretone) by The Poiret One Project
  Authors, via [Google Fonts](https://github.com/google/fonts/tree/main/ofl/poiretone). Used
  unmodified. A thin, geometric Art Deco display face with circular bowls - the closest open
  match found for the tall condensed look of Microsoft's (non-free, not bundleable) Niagara font,
  which Aditya pointed to directly. Single weight; used only for ClockScreen's big time digits
  (`AtomDisplayFontFamily`), not body text - too thin/unusual at normal sizes.

**License: SIL Open Font License 1.1** (https://scripts.sil.org/OFL) for both - permissive,
including commercial use; no attribution file is legally required for app bundling, but this one
documents provenance per the project's existing convention (see
`app/src/main/assets/wakeword/NOTICE.md`).
