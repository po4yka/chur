---
version: alpha
name: Chur Boundary Design System
description: A mobile-first design specification for Chur, a discreet local-first encrypted media archive built with Kotlin Multiplatform, Compose Multiplatform, thin Android and iOS shells, and a Rust-owned vault runtime. The visual language adapts monochrome precision, strict typography, hairline structure, restrained elevation, and machine-readable design tokens to a privacy-sensitive consumer application.
project: Chur
platforms:
  - Android
  - iOS
  - Kotlin Multiplatform
  - Compose Multiplatform
status: proposed
source_of_truth: DESIGN.md
source_of_truth_scope: visual and interaction contracts only
authority: rank 3 under the hierarchy in docs/README.md
related_documents:
  - README.md
  - docs/ARCHITECTURE.md
  - docs/CRYPTOGRAPHY.md
  - docs/ANDROID.md
  - docs/IOS.md

colors:
  light:
    primary: "#171717"
    on-primary: "#FFFFFF"
    accent: "#315EF7"
    accent-pressed: "#2448C9"
    accent-soft: "#E9EEFF"
    canvas: "#FAFAF9"
    surface: "#FFFFFF"
    surface-subtle: "#F4F4F2"
    surface-raised: "#FFFFFF"
    surface-sunken: "#EEEEEB"
    ink: "#171717"
    ink-muted: "#5C5C58"
    outline: "#DCDCD8"
    body: "#4F4F4B"
    muted: "#7C7C76"
    disabled: "#A7A7A1"
    hairline: "#E7E7E3"
    hairline-strong: "#CECEC8"
    focus: "#5B7CFF"
    selection: "#315EF7"
    selection-soft: "#DDE6FF"
    success: "#1F7A4C"
    success-soft: "#E7F5ED"
    warning: "#986600"
    warning-soft: "#FFF3D3"
    error: "#C93434"
    error-soft: "#FCE7E7"
    scrim: "#00000066"
    privacy-cover: "#FAFAF9"
  dark:
    primary: "#F5F5F3"
    on-primary: "#111111"
    accent: "#7D98FF"
    accent-pressed: "#A7B7FF"
    accent-soft: "#1C2852"
    canvas: "#0A0A0A"
    surface: "#111111"
    surface-subtle: "#171717"
    surface-raised: "#1D1D1D"
    surface-sunken: "#050505"
    ink: "#F5F5F3"
    ink-muted: "#A3A39D"
    outline: "#2A2A2A"
    body: "#C6C6C0"
    muted: "#8D8D86"
    disabled: "#62625D"
    hairline: "#2A2A2A"
    hairline-strong: "#444444"
    focus: "#9FB1FF"
    selection: "#7D98FF"
    selection-soft: "#253569"
    success: "#52AE7D"
    success-soft: "#123824"
    warning: "#D5AA52"
    warning-soft: "#3A2B0D"
    error: "#F06C6C"
    error-soft: "#451919"
    scrim: "#00000099"
    privacy-cover: "#0A0A0A"
  media:
    canvas: "#000000"
    chrome: "#0A0A0A"
    chrome-raised: "#171717"
    chrome-scrim: "#000000B8"
    chrome-scrim-soft: "#00000073"
    on-media: "#FFFFFF"
    on-media-muted: "#FFFFFFB8"
    hairline: "#FFFFFF24"
    selection: "#FFFFFF"
    danger: "#FF7B7B"
  brand:
    cord-on-light: "#A01818"
    cord-on-dark: "#D54A47"
    boundary-blue: "#315EF7"
    boundary-violet: "#7657F6"
    boundary-cyan: "#28B8A7"
    boundary-glow-soft: "#315EF71F"

typography:
  family:
    sans: "Geist Sans, Inter, SF Pro Text, Roboto, Noto Sans, system-ui, sans-serif"
    display: "Geist Sans, Inter, SF Pro Display, Roboto, Noto Sans, system-ui, sans-serif"
    mono: "Geist Mono, JetBrains Mono, SFMono-Regular, Roboto Mono, ui-monospace, monospace"
  display-large:
    fontSize: "40sp"
    fontWeight: 600
    lineHeight: "44sp"
    letterSpacing: "-1.20sp"
  display-medium:
    fontSize: "32sp"
    fontWeight: 600
    lineHeight: "36sp"
    letterSpacing: "-0.80sp"
  headline-large:
    fontSize: "28sp"
    fontWeight: 600
    lineHeight: "34sp"
    letterSpacing: "-0.56sp"
  headline-medium:
    fontSize: "24sp"
    fontWeight: 600
    lineHeight: "30sp"
    letterSpacing: "-0.36sp"
  headline-small:
    fontSize: "20sp"
    fontWeight: 600
    lineHeight: "26sp"
    letterSpacing: "-0.20sp"
  title-large:
    fontSize: "18sp"
    fontWeight: 600
    lineHeight: "24sp"
  title-medium:
    fontSize: "16sp"
    fontWeight: 600
    lineHeight: "22sp"
  title-small:
    fontSize: "14sp"
    fontWeight: 600
    lineHeight: "20sp"
  body-large:
    fontSize: "17sp"
    fontWeight: 400
    lineHeight: "24sp"
  body-medium:
    fontSize: "15sp"
    fontWeight: 400
    lineHeight: "22sp"
  body-small:
    fontSize: "13sp"
    fontWeight: 400
    lineHeight: "18sp"
  label-large:
    fontSize: "15sp"
    fontWeight: 500
    lineHeight: "20sp"
  label-medium:
    fontSize: "13sp"
    fontWeight: 500
    lineHeight: "18sp"
  label-small:
    fontSize: "11sp"
    fontWeight: 500
    lineHeight: "16sp"
  caption-mono:
    fontSize: "11sp"
    fontWeight: 450
    lineHeight: "16sp"
  code:
    fontSize: "12sp"
    fontWeight: 400
    lineHeight: "18sp"

spacing:
  none: "0dp"
  hairline: "1dp"
  xxs: "2dp"
  xs: "4dp"
  sm: "8dp"
  md: "12dp"
  lg: "16dp"
  2xl: "24dp"
  3xl: "32dp"
  5xl: "48dp"
  6xl: "64dp"
  7xl: "96dp"
  8xl: "128dp"
  screen-compact: "16dp"
  screen-medium: "24dp"
  screen-expanded: "32dp"

rounded:
  none: "0dp"
  xs: "4dp"
  sm: "6dp"
  md: "10dp"
  lg: "14dp"
  xl: "20dp"
  sheet: "24dp"
  pill: "999dp"

motion:
  instant: "0ms"
  press: "90ms"
  control: "120ms"
  state: "180ms"
  navigation: "240ms"
  sheet: "300ms"
  media-transform: "280ms"
  easing-standard: "cubic-bezier(0.2, 0, 0, 1)"
  easing-exit: "cubic-bezier(0.4, 0, 1, 1)"
  reduced-motion: "Replace spatial transforms with crossfades no longer than 120ms."

components:
  top-app-bar:
    height-compact: "56dp"
    height-expanded: "64dp"
    background: "canvas"
    divider: "hairline"
    typography: "title-large"
  bottom-navigation:
    visual-height: "64dp plus system inset"
    active: "accent icon and label"
    inactive: "ink-muted"
    indicator: "accent-soft"
  navigation-rail:
    width: "80dp"
    active-indicator: "accent-soft"
    active-content: "accent"
  button-primary:
    minHeight: "48dp"
    background: "primary"
    text: "on-primary"
    typography: "label-large"
    rounded: "md"
  button-secondary:
    minHeight: "48dp"
    background: "surface"
    border: "hairline-strong"
    typography: "label-large"
    rounded: "md"
  button-destructive:
    minHeight: "48dp"
    background: "error"
    typography: "label-large"
    rounded: "md"
  icon-button:
    visualSize: "40dp"
    touchTarget: "48dp"
    rounded: "pill"
  text-field:
    minHeight: "52dp"
    background: "transparent over current surface"
    border: "outline"
    focusBorder: "focus"
    focusLabel: "focus"
    cursor: "focus"
    textSelection: "selection-soft fill with accent handles"
    rounded: "md"
  secure-field:
    minHeight: "56dp"
    revealAction: "Explicit and never enabled by default"
    errorBehavior: "Neutral authentication language; no real/decoy oracle"
  search-field:
    minHeight: "48dp"
    background: "transparent over current surface"
    focusBorder: "focus"
    rounded: "md"
  segmented-control:
    minHeight: "40dp"
    background: "surface-subtle"
    selected: "surface-raised"
    selectedContent: "accent with text or shape cue"
    rounded: "md"
  filter-chip:
    minHeight: "36dp"
    touchTarget: "48dp"
    selectedBackground: "accent-soft"
    selectedContent: "accent with checkmark"
    rounded: "pill"
  media-tile:
    background: "surface-sunken"
    rounded: "xs"
    selectionStroke: "2dp selection plus checkmark"
    selectionCheck: "accent fill with contrasting checkmark"
    integrityBadge: "warning or error icon on opaque surface"
  album-card:
    background: "surface"
    border: "hairline"
    rounded: "lg"
    padding: "16dp compact, 24dp regular"
  list-row:
    minHeight: "56dp"
    divider: "hairline"
    padding: "0dp lg"
  settings-row:
    minHeight: "56dp"
    background: "transparent"
  selection-toolbar:
    minHeight: "56dp"
    background: "surface-raised"
    border: "hairline"
  bottom-sheet:
    background: "surface-raised"
    roundedTop: "sheet"
    maxWidthExpanded: "640dp"
  dialog:
    background: "surface-raised"
    rounded: "xl"
    maxWidth: "560dp"
  snackbar:
    background: "surface-inverse"
    rounded: "md"
    durationPolicy: "Persistent for security-relevant actionable failures"
  progress-row:
    minHeight: "64dp"
    background: "surface"
    progressColor: "accent"
    progressTrack: "surface-sunken"
  integrity-banner:
    background: "warning-soft or error-soft"
    requirement: "Icon, heading, explanation, and explicit action"
  privacy-cover:
    background: "privacy-cover"
    content: "Neutral public or branded surface; never a private thumbnail"
  media-viewer-chrome:
    background: "media.chrome-scrim"
    text: "media.on-media"
    autoHide: "After inactivity, except while accessibility focus is active"
  audio-player:
    background: "surface"
    waveform: "Encrypted derived asset"
    controls: "48dp minimum targets"
  empty-state:
    maxTextWidth: "360dp"
    illustration: "Optional abstract boundary mark; no lock cliché"
---

# Chur Design System

> **Status:** Proposed design direction  
> **Audience:** product design, KMP/CMP, Android, iOS, QA, accessibility, security, and agentic implementation contributors  
> **Related:** [README](README.md) · [Architecture](docs/ARCHITECTURE.md) · [Cryptography](docs/CRYPTOGRAPHY.md) · [Android](docs/ANDROID.md) · [iOS](docs/IOS.md)

Chur is a media-first private archive that can present a genuine public utility interface while keeping the encrypted vault behind an authenticated session. This document specifies how the product should look, behave, adapt, and communicate across Android and iOS.

The file deliberately follows the `design.md` pattern: machine-readable tokens first, followed by human-readable rationale, component behavior, screen guidance, responsive rules, accessibility requirements, and implementation constraints. It is an original Chur system, not a visual clone of Vercel.

The central visual rule is:

> **The interface supplies structure and confidence. User media supplies most of the color. Security supplies behavior, not decoration.**

---

## 1. Scope and authority

`DESIGN.md` is normative for:

- visual hierarchy and token semantics;
- shared Compose component appearance;
- public-shell, session-gate, private-vault, and decoy-vault presentation;
- compact, medium, expanded, landscape, and foldable composition;
- the presentation of privacy-sensitive transitions and errors whose behavior other documents define;
- accessibility, motion, content, and visual-regression expectations;
- prompts and constraints used by design or coding agents.

It is not a substitute for:

- the cryptographic specification;
- platform lifecycle and storage policy;
- byte-level protocols;
- App Store or Google Play policy review;
- user research or accessibility testing with assistive technology.

`DESIGN.md` is rank 3 in the authority hierarchy of [`docs/README.md`](docs/README.md#authority-hierarchy) and is normative for presentation only. Privacy-sensitive transitions, lock behavior, and error semantics are owned by [`docs/product/DISCREET_MODE.md`](docs/product/DISCREET_MODE.md), [`docs/security/PLAINTEXT_LIFECYCLE.md`](docs/security/PLAINTEXT_LIFECYCLE.md), and [`docs/ERROR_MODEL.md`](docs/ERROR_MODEL.md); this document specifies only how their required states appear.

When visual convenience conflicts with deterministic locking, non-oracular authentication, platform accessibility, or plaintext minimization, the security and accessibility invariant wins.

---

## 2. Source adaptation

The design direction adapts four useful traits from the Vercel-inspired `DESIGN.md` reference:

1. near-monochrome surfaces with precise neutral steps;
2. a 4-unit spacing rhythm;
3. geometric sans typography with restrained weights and optional mono technical labels;
4. hairlines and stacked, quiet elevation instead of generic heavy shadows.

Chur intentionally rejects the parts that do not fit a private mobile media product:

- marketing-page section bands as the routine application shell;
- pill-shaped primary actions everywhere;
- decorative gradients near authentication or private media;
- desktop-first navigation assumptions;
- browser hover as a necessary affordance;
- web typography values copied directly into Compose without Dynamic Type or font-scale testing.

---

## 3. Design thesis: Boundary Minimalism

The system is called **Boundary Minimalism**.

A boundary in Chur has three jobs:

- show where one surface or state ends;
- show what can be acted upon;
- show when the application has crossed from public to authenticated private context.

The boundary is expressed through:

- 1dp hairlines;
- measured spacing;
- restrained corner radii;
- clear surface polarity;
- compact selection strokes;
- an interrupted-frame brand mark;
- immediate privacy covers and lock-state transitions.

It is not expressed through:

- padlocks on every screen;
- glowing shields;
- hacker-terminal imagery;
- constant red/green security indicators;
- fake vault wheels;
- runes or mythological ornament.

### Core principles

1. **Media is the content.** The gallery grid should recede behind photos and video.
2. **Privacy has no spectacle.** Unlock, lock, integrity, and recovery are calm and precise.
3. **Public means credible.** Notes, Calculator, and Camera must look and behave like complete utilities.
4. **Locked means gone.** Private content is covered before animation and removed from restorable navigation state.
5. **Real and decoy look identical.** Visual or timing differences must not reveal the selected identity.
6. **Native where it matters.** Pickers, authentication, share sheets, keyboard behavior, and accessibility conventions stay platform-native.
7. **Adaptive by composition.** Larger screens add context and panes rather than scaling every element.
8. **Security states are explicit.** Locked, importing, committed, verification-required, corrupt, and recovery-required are not interchangeable spinners.
9. **Failure remains calm.** Explain the next action without exposing sensitive implementation details.
10. **Agent-operable.** Components and tokens have semantic names so automated contributors do not invent new visual languages per screen.

---

## 4. Product surfaces

Chur has four presentation domains.

### 4.1 Public shell

The implemented public shells are Notes, Calculator, Camera, and the Chur pet. Journal, public Files, or another utility would require separate product scope. It is a real workspace with its own data, navigation, empty states, editing behavior, and settings.

Requirements:

- no private counts, names, recents, thumbnails, or background tasks appear;
- no permanent lock, shield, or secret-vault affordance reveals the private function;
- public content does not adopt the media viewer palette;
- a public-shell change must not change the cryptographic identity;
- hidden access gestures must remain discoverable to the owner through onboarding and settings, not visible as suspicious permanent chrome.

### 4.2 Session gate

The session gate includes password, platform authentication, recovery, re-enrollment, migration, and lockout-safe error presentation.

Requirements:

- one focused task per compact screen;
- no private media behind fields, even blurred;
- no different copy, spacing, timing, color, or vibration for real and decoy credentials;
- biometric UI remains platform-native;
- password failure copy is neutral, for example `Unable to unlock`;
- recovery consequences are explained before destructive action.

### 4.3 Private vault

The private vault is a media-first application with Library, Albums, Search, Viewer, Import, and Settings.

Default compact navigation:

```text
Library · Albums · Search · Settings
```

Import is a contextual primary action, not necessarily a permanent fifth destination.

### 4.4 Privacy surfaces

Privacy surfaces include:

- app-switcher cover;
- screenshot/capture warning where supported;
- locked placeholders;
- neutral notifications;
- export disclosure;
- background-task status;
- panic lock.

A privacy cover must be visually complete before the private content can be snapshotted.

---

## 5. Brand identity

### 5.1 Name and voice

Use **Chur** in title case. Avoid `CHUR`, `Chur Crypto`, and `Chur Secure` in ordinary product UI.

The name suggests a boundary around what belongs to the user. The visual identity should imply ownership and authorized passage without literal folklore costume.

### 5.2 Mark direction

The primary launcher mark is a silver mirror charm repelling a small horned
charcoal spirit. Its reflected silhouette makes the protective boundary visible
without a literal security symbol. Silver, ivory, and charcoal use the interface's
neutral palette; Android's launcher ground is `#0A0A0A`, while iOS uses the native
System Dark fill. The mirror, reflection, and spirit are separate transparent
layers in `apps/iosApp/ChurMirror.icon`. Native specular treatment applies to the
mirror; the character detail keeps its authored material. A contrast-adapted Mono
layer supports Clear and Tinted appearances. Android has a separate one-color
alpha mask. Source artwork and generation prompts are in `art/app-icon/`.

The red interrupted ring remains a separate restrained private-surface identity
mark. Blue remains the functional focus and selection color; semantic error uses
its separate error token. Neither the ring nor the mirror charm signals a locked or
error state. Launcher colors do not change interface color tokens.

Do not use as the primary mark:

- padlock;
- shield;
- keyhole;
- fingerprint;
- crossed-out eye;
- camera inside a lock;
- rune collage;
- medieval gate;
- fake Cyrillic lettering.

### 5.3 Boundary Glow

The only optional decorative device is a large, low-opacity glow:

```text
boundary-blue → boundary-violet → boundary-cyan
```

Allowed:

- onboarding;
- product introduction;
- large brand previews;
- design-system demonstrations.

Forbidden:

- password and recovery fields;
- private media grids;
- public utility surfaces;
- integrity and success messages;
- routine app backgrounds;
- app-icon micro-gradients.

---

## 6. Color

### 6.1 Philosophy

```text
Neutral structure + user media + one boundary accent
```

Primary actions are near-black on light surfaces and near-white on dark surfaces. Blue is reserved for focus, selection, progress, links, and explicit active state.

The app's Material primary is neutral ink. Components whose selected or focused state
would otherwise inherit Material primary use the Chur blue tokens explicitly:
outlined fields, text selection, navigation items, progress bars, checked controls,
and the active Albums list/grid choice. An active choice keeps a text or shape cue
in addition to color.

This prevents Chur from becoming a generic blue dashboard and leaves the strongest chroma to user content.

### 6.2 Surface ladder

Light:

```text
canvas #FAFAF9
surface #FFFFFF
surface-subtle #F4F4F2
surface-raised #FFFFFF
surface-sunken #EEEEEB
ink #171717
```

Dark:

```text
canvas #0A0A0A
surface #111111
surface-subtle #171717
surface-raised #1D1D1D
surface-sunken #050505
ink #F5F5F3
```

Media viewer:

```text
canvas #000000
chrome scrim #000000B8
content #FFFFFF
```

### 6.3 Semantic rules

- Locked state is neutral, not red.
- Successful biometric authentication does not trigger a large green celebration.
- Decoy state has no special tint.
- Integrity uncertainty is warning; confirmed corruption is error.
- Migration is neutral progress unless action is required.
- Empty and no-results states are neutral.
- Color is always paired with text, iconography, state semantics, or selection geometry.

### 6.4 Contrast targets

- ordinary text: at least 4.5:1;
- large text and essential icons: at least 3:1;
- focus indicators: at least 3:1 against adjacent surfaces;
- viewer controls: test against both black chrome and representative bright/dark media;
- selection: stroke plus checkmark, never color alone.

---

## 7. Typography

### 7.1 Typeface strategy

The system uses Geist-like geometric clarity while preserving multilingual coverage and native accessibility.

Preferred stack:

```text
Geist Sans → Inter → SF Pro / Roboto → Noto Sans → system sans
Geist Mono → JetBrains Mono → SF Mono / Roboto Mono → system mono
```

Requirements:

- verify glyph coverage for all shipped locales;
- use clean fallback for Cyrillic, Georgian, Arabic, CJK, and other scripts;
- prefer platform typography where it materially improves Dynamic Type or locale support;
- security-critical readability must not depend on a custom font;
- display weight stops at 600;
- body copy is never monospaced;
- mono is reserved for diagnostic IDs, format versions, and advanced technical details.

### 7.2 Hierarchy rules

- headings use sentence case;
- large headings use modest negative tracking;
- body copy uses normal tracking;
- routine labels are not all caps;
- metadata truncates only after preserving the most distinguishing information;
- filenames can wrap where disclosure is already intended;
- password and recovery material use secure text behavior, not typographic gimmicks.

### 7.3 Font scaling

Every screen must be tested at:

```text
100% · 130% · 160% · 200%
```

At large scale:

- controls grow vertically;
- labels wrap;
- bottom navigation may switch to rail or simplified labels;
- dialogs become full-screen sheets;
- media grids keep usable tiles rather than preserving column count;
- no essential action is clipped.

---

## 8. Layout and spacing

### 8.1 Grid

Use a 4dp base rhythm. The 2dp token is reserved for optical correction and hairline-adjacent adjustments.

Measure the free pane after system insets, hinges, and navigation. Use dp
in Compose and points in UIKit. Center the page within this pane.

| Pane width | Tracks | Outer margin | Track gap |
|---|---:|---:|---:|
| Below 600 | 4 | 16 | 16 |
| 600–839 | 8 | 24 | 16 |
| 840 and above | 12 | 32 | 24 |

Limit page content to 1280, prose and editors to 672, forms to 480, and
dialogs to 560. Use a single column for a task. Split settings into equal
halves only when each pane has at least 320. Album cards span whole tracks.
Increase the span for larger text. Preserve the dense media grid in §11.1
and the full viewport for camera, playback, and direct manipulation.

Use 4–8 within a component, 12–24 between fields, and 32–48 between
groups. Leave at least twice the internal gap between groups. Reserve
64, 96, and 128 for major page sections. Use 16 for compact card padding
and 24 on larger panes. Keep 16 on narrow grid cards. Keep the inner
corner radius equal to the outer radius minus the inset, with a minimum of
zero. Use space before adding a surface or separator.

Keep labels visible. Align prose to the leading edge and numeric results
to the trailing edge. Use tabular figures for changing numbers. Allow at
least 48 by 48 for shared controls with 8 between separate actions. Give
the primary form action the full field width and 24 by 12 padding.
Let control groups wrap or scroll before they displace the content.
Limit titles and previews in lists to two lines. Keep the full text in
the editor or detail view.

### 8.2 Compact

Typical phone portrait:

- single pane;
- bottom navigation;
- edge-to-edge media grid;
- sheets for contextual actions;
- one focused unlock or recovery task;
- viewer chrome over black media canvas.

### 8.3 Medium

Large phone landscape, small tablet, foldable posture:

- navigation rail where useful;
- two-column settings or albums;
- Library may show persistent filters;
- viewer metadata may use a side sheet;
- public Notes may expose list plus editor.

### 8.4 Expanded

Tablet and large landscape:

```text
Navigation rail | collection/list pane | detail/viewer pane
```

Rules:

- do not stretch compact cards to full width;
- cap forms at 480dp;
- cap body copy at readable measure;
- preserve media aspect ratio;
- allow viewer metadata to remain visible without covering content;
- add context rather than oversized empty space.

### 8.5 Foldables

- treat hinges as layout boundaries;
- do not place unlock fields or primary actions across a hinge;
- dual-pane Library/Viewer is preferred when posture allows;
- moving between postures must not surface private snapshots;
- lock remains global to the session, not per pane.

---

## 9. Shape, stroke, and elevation

### 9.1 Shape

Chur uses moderate radii:

- 4–6dp for media and precise utility surfaces;
- 10dp for fields and buttons;
- 14–20dp for cards and dialogs;
- 24dp for sheets;
- pills only for chips, compact status, and circular controls.

Primary actions are not marketing pills.

### 9.2 Hairlines

Hairlines are the primary structure:

- grouped row boundaries;
- field outlines;
- cards over same-tone backgrounds;
- selection and focus geometry;
- navigation separation.

Avoid nested borders that create visual noise.

### 9.3 Elevation

Use the smallest elevation that communicates modality.

| Level | Treatment | Use |
|---|---|---|
| 0 | no shadow | canvas, media grid, app bars |
| 1 | hairline only | cards, rows, fields |
| 2 | hairline + very soft stacked shadow | floating toolbar, dropdown |
| 3 | soft stacked shadow + scrim | sheet, dialog |

Do not use one generic heavy Material shadow on every card.

---

## 10. Navigation

### 10.1 Vault destinations

Compact default:

```text
Library
Albums
Search
Settings
```

Private notes are a contextual flow opened from Library → Browse → Private notes. Their list, search, and explicit-save editor are separate from the public Notes shell. See [`docs/product/PRIVATE_NOTES.md`](docs/product/PRIVATE_NOTES.md).

Viewer, selection, import, export, recovery, and integrity are contextual flows. Import is not a destination: it is the primary floating action on Library and a contextual action inside an open album. These four destinations and this import placement are the decided compact set; a fifth destination is a change to this section, not a product option.

### 10.2 Public shell navigation

Public navigation follows the selected utility. It must not resemble the private vault navigation so closely that it feels fake, but it remains part of the same token system.

Examples:

- Notes: folders/list/editor;
- Camera: photo and video capture, local public album, export, and confirmed deletion;
- Calculator: single-purpose keypad with history;
- Files: locations/list/detail.

### 10.3 Navigation state and privacy

- private destinations are never restored after process death;
- a lock transition destroys private back-stack projections;
- notification and deep-link handling enters through the public/locked root;
- no deep link bypasses the session gate;
- viewer state is not rendered beneath the privacy cover during relaunch.

---

## 11. Library and media grid

### 11.1 Grid behavior

- media tiles are edge-efficient and visually quiet;
- photo and video thumbnails start concealed by a mosaic in each unlocked session; the same `Hide thumbnails` switch controls the grid and list in every library and search scope;
- the concealment switch remains available during selection; its label and checked state form one accessible control;
- opening an item shows the normal viewer; returning keeps the current concealment choice, and the next unlock restores concealment;
- while a concealed thumbnail loads or fails, show a neutral placeholder; never show the plain thumbnail between rendition changes;
- the mosaic is a visual aid, not a security boundary: colour and shape can remain recognizable; session gates and privacy covers still use opaque neutral surfaces;
- grid gaps use 2–4dp depending on density;
- selection uses a 2dp outline plus checkmark;
- duration, Live/RAW/spatial indicators use compact overlays only when necessary;
- failed thumbnail and integrity states use deliberate placeholders;
- placeholder icons use muted ink rather than a low-contrast outline;
- integrity badges have an opaque surface behind warning or error icons, so their contrast does not depend on the thumbnail;
- grid loading uses stable geometry to avoid layout jumps;
- the column count is `floor(available_width / target_tile)`, clamped to 3 through 8 columns, with `target_tile` 112dp compact, 148dp medium, and 180dp expanded; gaps are 2dp compact and 4dp above. The result is deterministic for a given width, so a screenshot test pins it and density needs no separate setting.

### 11.2 Timeline grouping

Group by meaningful time ranges:

```text
Today
Yesterday
August 2026
July 2026
Earlier
```

Do not expose precise timestamps in public surfaces or notifications.

### 11.3 Empty Library

Recommended structure:

```text
Boundary mark or neutral media placeholder
Your private library is empty
Import photos, videos, or audio stored on this device.
[Import]
```

Avoid security marketing copy after onboarding.

### Recently added and incoming shares

[Recently added](docs/product/RECENTLY_ADDED.md) is a Library scope ordered by import time, not capture time. It keeps the normal filters, paging, selection, and viewer behavior; it excludes local private notes.

[Share to Chur](docs/product/INCOMING_SHARES.md) first shows a neutral count-only public notice, then normal authentication and private destination confirmation. The user selects All items or an existing album. Keep actions reachable with large text; do not show a filename in the public notice or save pending private UI state. Progress/cancel uses the normal import card and reports saved partial results.

### 11.4 Selection mode

Selection replaces ordinary navigation chrome. The top bar contains the count,
Clear selection and Lock. A bottom action panel replaces the destination tabs
until selection ends. It exposes Export, Add to album and Move to Trash directly;
Trash selection exposes Restore and Delete permanently. More contains Select
loaded items, encrypted export, tags, favorites and album-specific move/removal
commands, without duplicating the direct actions. UIKit owns the native toolbar
on iOS; Android uses the shared Compose action panel over its Haze material.

During an operation, ordinary selection actions, Clear selection and Back are
blocked while Lock and panic remain available. Menus and dialogs retain a direct
privacy exit. Native actions belong to the exact current selection and are
retired when that selection or its blocking state changes.

The lock control stays in the top selection bar: [`docs/product/DISCREET_MODE.md`](docs/product/DISCREET_MODE.md#the-panic-gesture), "The panic gesture", makes the panic reachable from every private screen without a step first, and "Clear selection" would be that step.

A long press on an item that does not move starts selection mode with that item selected, with the haptic of §22.4. While a selection runs, a tap adds or removes an item. A long press that moves drags the item, or the selection that contains it, to the album tray, or reorders a manually sorted album. Each item gives a screen reader or a switch the same choice as its long-click action, named `Select` or `Deselect`.

Destructive actions require precise scope:

```text
Remove from album
Move to Trash
Restore from Trash
Delete permanently
Delete exported/source copy
```

These are never collapsed into one ambiguous `Delete`.

---

## 12. Albums and search

### 12.1 Albums

An open album shows a horizontally scrollable path from Albums through its ancestors to the current album. Albums stays visible; ancestors are links, and the current album is selected. Immediate subalbums appear below the path. Back clears selection first, then opens the parent album, then the organizer. See [`docs/product/ALBUM_NAVIGATION.md`](docs/product/ALBUM_NAVIGATION.md).

Album cards use media mosaics without decorative tint. The UI does not expose cryptographic Security Collections as ordinary Albums.

Album card content:

- cover mosaic;
- album name;
- item count;
- album title, count, path, and supported organization actions; collection sharing stays a separate access-control surface.

The Albums list/grid choice marks the active view with both a checkmark and
the blue accent. The inactive choice uses muted ink. Album rename fields use
the same blue focus border, label, and cursor as other outlined fields.

### 12.2 Search

Search is local and private. The bounded query of [`docs/format/CATALOG_SCHEMA_V1.md`](docs/format/CATALOG_SCHEMA_V1.md) §16 uses the combined metadata/content FTS of [catalog v10](docs/format/CATALOG_SCHEMA_V10.md). [Content search](docs/product/CONTENT_SEARCH.md) owns foreground indexing, retry/rebuild/clear, partial results, and English/Russian OCR limits. Public Notes and private-note bodies are not part of this media Search screen.

Library and an open Album offer search inside the current media scope. iOS uses a `UISearchController` attached to the current navigation item, with the shared Compose body displaying results; Android uses the shared private search field. The global Search tab remains available. A query is intersected with scope and kind filters by the catalog before counting or paging. Filtered album order cannot be rearranged.

Clear or native Cancel restores the current scope. Viewer Back restores the searched list and its text; changing scope or destination clears the text. Selection, dialogs and operations retire or disable search input while Lock remains reachable. Native delegates are bound to the exact scope/session and retired before their text, focus and presentation are cleared. Lock and background exit clear query state and private native controls. Trash has erased its FTS entry and offers no text field.

Rules:

- query text is never persisted outside the unlocked session unless an explicit encrypted history feature is approved;
- no query appears in logs, screenshots, notifications, or analytics;
- suggestions do not leak real-vault content into public/decoy identity;
- loading and indexing states explain local processing without technical alarm;
- filters use chips with 48dp touch targets.

No-results copy:

```text
No matching items
Try another word or remove a filter.
```

---

## 13. Media viewer

### 13.1 Photo

- black canvas;
- media centered at correct aspect ratio;
- tap toggles chrome;
- a swipe moves to the adjacent item of the scope the viewer was opened from;
- zoom and pan follow platform expectations;
- metadata appears in a sheet or side pane;
- screenshots/capture policy remains explicit and platform-honest.

### 13.2 Video

- controls use native-feeling playback behavior;
- seek begins only after authenticated ranges are available;
- buffering distinguishes network/source wait from integrity failure;
- integrity failure stops playback and offers quarantine/verify action;
- duration and controls remain readable over varied content.

### 13.3 Audio

Audio viewer includes:

- title or safe fallback label;
- encrypted cover art or neutral artwork;
- the cover remains visible during audio playback, with waveform and controls available;
- waveform as an encrypted derived asset;
- elapsed/remaining time;
- play, seek, speed, and output controls;
- optional transcript only when explicitly enabled and encrypted.

### Documents and private notes

[Document viewing](docs/product/DOCUMENTS_AND_FILES.md) shows metadata and bounded text/PDF previews. Unsupported, protected, malformed, and oversized previews keep export available. Do not execute markup, expose external links, or silently send a document to another viewer.

[Private notes](docs/product/PRIVATE_NOTES.md) have a separate list, search, editor, pin order, and Trash. Save is explicit. Errors retain the draft for retry. An ordinary lock conceals the editor immediately and then saves the text or keeps an encrypted draft. Panic lock discards unsaved text. Apply private input, clipboard, and accessibility guards. Do not reuse public Notes persistence or imply that notes synchronize.

### 13.4 Chrome auto-hide

Do not auto-hide while:

- TalkBack/VoiceOver focus is inside controls;
- keyboard navigation is active;
- a menu or sheet is open;
- a destructive confirmation is pending;
- an integrity warning needs acknowledgment.

---

### 13.5 Native private presentations on iOS

New album, Add/Move to album and Tags use UIKit sheets with medium and large
detents. Viewer Info and Export original use a popover anchored to the native
command on regular-width screens and a sheet on compact screens. Their forms,
metadata and actions remain Compose content; Android retains its existing
presentations. Delete confirmations and nested form menus retain their shared UI.

The presentation keeps Lock and hide above its scrolling content and its closing
actions below it. Swipe or outside dismissal closes only that presentation; it
does not navigate or select a destination behind it. Underlying commands stay
blocked until dismissal finishes. A chosen export destination opens the system
picker only after UIKit closes the chooser and the route rechecks its current
session, item or selection, and operation. Lock and background exit immediately
conceal the presentation and revoke its content and queued actions.

Each modal controller embeds its Compose child using UIKit safe-area and keyboard
layout guides, without inheriting the originating controller's window insets.
Navigation frames own their bar items and Lock/Back controls; inactive or retired
control targets cannot dispatch into the current frame.

### 13.6 Scroll-reactive native chrome on iOS

Library, Album, Albums and media search report the actual edges of their main
Compose grid or list. At the top, the native navigation background is transparent;
away from the top it adds a native separator using the system separator color.
Its command groups retain their native Liquid Glass. The tab bar uses
its system background while more content follows and becomes transparent at the
bottom. Short, non-scrolling content is at both edges. Header filters, album drop
trays and modal forms do not drive these appearances.

This changes only UIKit bar appearances: controls, titles, safe areas and scroll
positions remain fixed. Lock stays directly available, and selection, operations,
active native search, private presentations and native transitions retain their
ordinary system appearance. Unblocking reads the current viewport again. Each
observer belongs to one scene, query and viewport visit; inactive or retired
observers cannot change another screen or a freshly unlocked session. Android
keeps its existing Compose/Haze chrome without installing a scroll observer.

Compose owns the actual scrolling. Do not manufacture a hidden UIScrollView to
drive UIKit's automatic scroll tracking, or describe this explicit appearance
projection as native tab-bar minimization or automatic scroll-edge effects.

## 14. Unlock and session gate

### 14.1 Unlock screen

Compact hierarchy:

```text
Chur or neutral shell identity
Short instruction
Secure field or native biometric action
Primary unlock action
Recovery / other method
Privacy-safe error region
```

The screen must not reveal:

- private item count;
- last opened album;
- real/decoy identity;
- exact reason a candidate slot failed;
- whether a different credential exists.

### 14.2 Biometrics

Biometric prompts are native. Chur may explain why authentication is requested before the system prompt, but must not draw a fake fingerprint/Face ID dialog.

### 14.3 Panic lock

Panic lock:

- is immediate;
- covers content before other animation;
- stops players and invalidates session handles;
- returns to the configured public surface;
- has no celebratory feedback;
- does not delete data.

### 14.4 Auto-lock settings

Use explicit choices:

```text
After 30 seconds
After 1 minute
After 2 minutes (default)
After 5 minutes
```

Each choice counts idle time while Chur is in the foreground. Leaving the
application still locks at once, whatever the choice
(`docs/security/PLAINTEXT_LIFECYCLE.md` §7, `docs/ANDROID.md` §19.3), so no
choice gives a grace period after the user leaves. That holds while a system
prompt Chur asked for is up: a permission or Photos access request, a delete
confirmation, the device check before a recovery phrase (on Android, from
API 30 or under "Biometrics only"), or the local network alert. Such a prompt
keeps the lock off only while the user answers it with Chur in front, and
leaving during it locks at once (`docs/ANDROID.md` §19.3,
`docs/IOS.md` §21.2). The iOS local network alert is the exception.
The app cannot see it, so its prompt lasts for the complete peer connection
that the user starts (`docs/IOS.md` §27). iOS usually asks only once, so usually
no alert shows. During that time, a return from Control Center, Notification
Center, or the app switcher finds the vault open. Leaving Chur still locks at once, and the chosen limit is the
backstop. A picker, the share sheet, or a system screen that can take the
whole screen cannot be told apart from leaving, so it keeps the lock off until
it returns. The Android device check on API 29, which can open the full-screen
device credential screen, and the Android device slot enrollment prompt are in
this group (`docs/ANDROID.md` §19.3). The chosen limit is the backstop for a
user who walks away from one. So the time
spent in a picker is idle time: a pick that takes longer than the chosen limit
returns to a locked vault and imports nothing, and the user unlocks and picks
again. Work with a progress card counts as use until it ends or the user
cancels it. For an import, that includes the phases on the device: the iOS
fetch of an iCloud original, and the opening and previews of each item. So a
short choice does not stop a batch in the middle, and the limit counts from
the end of the work. v1 has no "Immediately" choice: leaving already locks
at once, and a zero foreground limit would lock the vault on the next idle
check, before the user could use it, change the choice back, or come back
from a picker with a pick. v1 has no "When
device locks" choice either: with the immediate background lock it would add
nothing. The choice is one device-wide public setting, the same in every
identity (`docs/security/DECOY_VAULT.md` §10).

Explain the interaction with background playback, imports, exports, and platform limitations.

---

## 15. Import

### 15.1 Entry

Use the system picker. Do not recreate the user's Photos or Files library inside Chur before permission is granted.

### 15.2 Progress

An import row shows:

- neutral item preview when safe;
- phase;
- byte or item progress where known;
- cancel action;
- privacy-safe failure.

Phases:

```text
Preparing
Encrypting
Verifying
Adding to library
Complete
```

Do not report success before the encrypted object and catalog transaction commit.

### 15.3 Original deletion

After success, present a separate choice:

```text
Keep original
Review source deletion
```

Do not imply secure physical erase. Explain that deletion is handled by the operating system and may remain in recently deleted, backups, or other copies.

Keep original is the default and asks for nothing. Review source deletion asks for photo-library access at that moment, not at import, and the operating system shows the items and confirms before it deletes them. Where an original cannot be found, say where the user can delete it.

### 15.4 Derived assets

Thumbnail, preview, poster frame, waveform, OCR, or index generation may continue after the original commits. UI distinguishes:

```text
Original protected
Preview still processing
```

A derivative failure must not look like loss of the original.

---

## 16. Export and sharing

### 16.1 Disclosure

Export creates plaintext outside the vault. This consequence is stated before the first export and in sensitive destinations.

Recommended copy:

```text
The exported copy is no longer protected by Chur. The destination app or service may retain it.
```

### 16.2 Destination flow

Use native share/save UI. Chur does not draw a fake destination picker.

An open album offers **Export album**. The confirmation explains that the album and its subalbums are copied to a new folder and that the destination may retain plaintext. The native folder picker runs once for the batch. Export covers the complete album tree, independent of the visible filter or loaded page. Progress names the current item count; cancellation or failure reports completed copies without claiming a complete export. See [`docs/product/ALBUM_EXPORT.md`](docs/product/ALBUM_EXPORT.md).

### 16.3 Progress and failure

- show verification before exposure where policy requires complete verification;
- delete or revoke partial output when the destination allows it;
- distinguish cancellation from integrity failure;
- do not expose scratch paths or filenames in errors.

### 16.4 Encrypted collection sharing and archives

Encrypted collection sharing is visually distinct from plaintext export:

```text
Export a copy
Share encrypted access
```

Collection sharing has no user interface or transport in the current build ([ADR-0065](docs/adr/0065-peer-only-sync-without-accounts.md)). A future interface must state recipient verification, permissions, and forward-only revocation.

[Selective encrypted archives](docs/product/SELECTIVE_ENCRYPTED_EXPORT.md) are a separate action with an independent password, **Save to Files** or **Share**, and separate-vault restore or logical import. Do not present them as revocable collection access. [External file encryption](docs/product/EXTERNAL_FILE_ENCRYPTION.md) is also available from Public Settings and does not add files to the library.

---

## 17. Recovery

Recovery screens use more space and more explicit explanation than routine settings.

### 17.1 Recovery setup

Flow:

1. explain what recovery can and cannot restore: the phrase opens the vault when the password or PIN is forgotten, and it brings back no item that neither the device nor a backup file still holds; from Settings this explanation comes before step 2, for a first phrase and for a replacement alike;
2. require device authentication: the platform prompt (screen lock or biometrics) under the device-slot policy in force, so with `Biometrics only` on only biometrics pass; a device with no factor that policy admits gets no phrase and is told to set one up first; setup inside vault creation asks nothing more, because the user has just entered the vault credential;
3. reveal mnemonic/QR only on explicit action;
4. prevent accidental screenshots only where platform support is honest;
5. ask the user to verify saved material;
6. confirm that the recovery slot committed;
7. offer secure exit.

### 17.2 Recovery material

- never truncate;
- never auto-copy;
- clearly label copy risk;
- use readable grouping and checksum feedback;
- offer accessible spoken alternatives without reading secrets automatically;
- clear from UI and clipboard according to explicit policy: the phrase stays on screen, with the display kept awake, until the user confirms it or ten minutes after it appeared; any lock before confirmation clears it and commits no slot.

### 17.3 Irrecoverable mode

Device-bound-only mode needs a high-friction confirmation explaining that device loss, uninstall, or key invalidation may permanently destroy access.

Do not use vague copy such as `Maximum security` without loss semantics.

---

## 18. Real and decoy vaults

The real and decoy experiences must share:

- theme;
- component geometry;
- typography;
- unlock timing envelope;
- navigation structure;
- error wording;
- haptics;
- loading behavior;
- empty and settings states.

They must not share private data or caches, but the design must not reveal that separation.

Forbidden:

- decoy badge;
- different accent;
- fewer navigation destinations by default;
- `Demo` or `Safe mode` label;
- visibly shorter authentication delay;
- special exit animation;
- obvious sample-content styling.

Decoy content should be credible and editable, not a static gallery of stock images.

---

## 19. Public Notes, Camera, Calculator, and Chur

### 19.1 Notes

Public and private notes share the [Markdown source editor and offline preview](docs/product/MARKDOWN_NOTES.md), with separate persistence and privacy policies. Existing plain-text notes retain their format; preview never rewrites source.

- familiar list/detail model;
- true create, edit, delete, search, and folders/tags as product scope allows;
- no private-vault metadata in suggestions;
- standard text-editor spacing and selection;
- calm neutral empty state.

### 19.2 Camera

Camera captures photos and video and saves each completed file automatically to the local public album. The gallery supports viewing, selection, export, and confirmed deletion. Display the public-data disclosure before first capture. Permission refusal, unavailable hardware, cancellation, full storage, and failed save retain a visible Settings/vault entry. Saved photos and videos are not encrypted by Chur and are not system Photos entries. Apply the bounds and backup policy in [Discreet Mode](docs/product/DISCREET_MODE.md#camera-and-public-album).

Journal remains an unimplemented exploration, not a selectable shell.

### 19.3 Calculator

- credible keypad geometry;
- 48dp minimum targets;
- history only if it behaves like a real calculator;
- no stereotypical `enter secret PIN and press equals` as the only access mechanism;
- secret access is configured, documented to the owner, and does not compromise ordinary calculations.

### 19.4 Chur

Start with one solid charcoal background from the status bar to the bottom edge
in both themes. The user can switch to a landscape or start the star game.
Keep the pet’s face visible. Show the firefly and treat during play.
Place Settings in the top corner and group the four care icons below the pet.
Give each icon a localized accessibility label and a touch target of at least
48dp. All care actions remain available with reduced motion.

### 19.5 Consistency boundary

Public utilities use Chur tokens but preserve domain conventions. The calculator may use a denser dark surface; Notes may use warm light canvas. They should not all look like the vault with labels changed.

---

## 20. Integrity and corruption

### 20.1 State hierarchy

```text
Verification recommended
Verification in progress
Verified
Incomplete
Corrupt
Quarantined
Unsupported format
Migration required
```

Each state has distinct language and actions. These are presentation names, not stored values: each one is derived from the object row's `state` and `integrity_summary` by the table in [`docs/format/CATALOG_SCHEMA_V1.md`](docs/format/CATALOG_SCHEMA_V1.md) §5.1, which owns both enums. A name that does not appear in that table is not renderable.

### 20.2 Integrity banner

A banner contains:

- icon;
- concise heading;
- one-sentence explanation;
- primary next action;
- optional details link.

Examples:

```text
Verification required
This item has not been checked completely on this device.
[Verify]
```

```text
Item could not be verified
Chur stopped reading this item because its encrypted data is incomplete or altered.
[Quarantine] [Details]
```

Do not show stack traces, chunk numbers, object keys, paths, or cryptographic jargon in default UI.

### 20.3 Quarantine

Quarantined objects remain visually separated from the normal library and are never silently retried in viewers. Recovery/repair actions explain whether they can alter the object.

---

## 21. Loading, empty, and offline states

### Loading

- preserve final geometry;
- use subtle neutral skeletons for media grids;
- avoid pulsing effects under reduced motion;
- never render an old private thumbnail while a new session loads.

### Empty

Explain the available action without marketing repetition.

### Offline

A local vault remains usable. Offline is not an error unless a requested remote operation depends on connectivity.

### Locked background work

Synchronization does not run while the vault is locked. Locked work must not open the catalog, derive vault keys, or run OCR. Public status must be neutral. The iOS incoming Share queue is a separate encrypted transport and must not expose filenames or destinations before unlock. Reconciliation, garbage collection, and integrity scans require an unlocked session.

---

## 22. Motion and haptics

### 22.1 Motion principles

- lock first, animate second;
- opacity and scale changes are subtle;
- no parallax on authentication;
- no spring bounce for integrity or recovery;
- media shared-element transitions must not delay privacy cover;
- navigation motion respects platform direction and back behavior.

### 22.2 Durations

- press: 90ms;
- simple state: 120–180ms;
- navigation: about 240ms;
- sheets: about 300ms;
- media transform: about 280ms;
- privacy cover: immediate or the shortest platform-safe transition.

### 22.3 Reduced motion

When reduced motion is enabled:

- replace spatial transforms with short crossfades;
- disable decorative glow animation;
- avoid zooming media into place;
- keep progress numerically or textually understandable;
- never remove state feedback entirely.

### 22.4 Haptics

Use platform haptics sparingly:

- selection mode entered;
- destructive action confirmed;
- unlock accepted through platform auth;
- critical integrity failure.

Do not create different real/decoy haptics.

---

## 23. Accessibility

### 23.1 Touch targets

- Android/shared Compose interactive target: at least 48×48dp;
- iOS-native shell controls: at least 44×44pt;
- visible icon may be smaller inside the target;
- adjacent media selection targets must not overlap ambiguously.

### 23.2 Screen readers

Examples:

```text
Photo, selected, taken 14 August 2026
Video, 2 minutes 18 seconds, not selected
Importing item 3 of 12, 46 percent
Vault locked
Verification required, action available
```

Do not announce:

- cryptographic object IDs;
- private path names;
- real/decoy identity;
- hidden access gestures on public screens;
- complete recovery material without explicit user action.

### 23.3 Focus

- every modal traps focus appropriately;
- focus returns to the invoking control;
- privacy cover receives focus before background snapshot where feasible;
- viewer auto-hide pauses during accessibility focus;
- hardware keyboard traversal is logical on tablets.

### 23.4 Accessible authentication

Do not require memory, transcription, or puzzle solving as the only authentication path. Support password managers and platform credential behavior where compatible with the threat model. Explain errors without revealing which secret was close or valid for another identity.

### 23.5 Contrast and non-color cues

All selection, integrity, destructive, and disabled states require a non-color cue.

---

## 24. Localization

- allow 30–40% text expansion;
- support RTL mirroring for navigation and directional icons;
- do not mirror media itself;
- verify Cyrillic and Georgian samples early;
- use locale-aware dates while keeping cryptographic/diagnostic IDs locale-independent;
- avoid concatenated sentence fragments;
- pluralize item counts correctly;
- security and recovery copy requires human review in every shipped locale.

Test strings should include:

```text
Русский: Защищённая библиотека
ქართული: დაცული ბიბლიოთეკა
Arabic RTL sample
Long German action labels
CJK filename and album names
```

---

## 25. KMP and Compose implementation

### 25.1 Source of tokens

The frontmatter defines the design values. Production tokens live in
`shared/app/src/commonMain/kotlin/dev/po4yka/chur/app/theme/ChurTheme.kt` as
`ChurLightColors`, `ChurDarkColors`, `ViewerColors`, and `ChurSpacing`.
The same package defines `ChurSize` and `PageGrid` in `Grid.kt`.
`ChurPage.kt` applies the grid and the form and action defaults.
`DesignRulesTest` checks the shipped light/dark accent, focus, selection,
surface, warning, error, and cord values. `ChurTheme(dark, content)` installs
both the Material scheme and text-selection colors.

### 25.2 Material mapping

Material 3 may provide semantics and primitives, but Chur owns final tokens.

```text
Material colorScheme.primary       ← Chur ink (neutral primary actions)
Material colorScheme.secondary     ← Chur accent
Material colorScheme.background    ← Chur canvas
Material colorScheme.surface       ← Chur surface
Material colorScheme.outline       ← Chur outline
Material colorScheme.error         ← Chur error
```

Do not use Material primary as a shortcut for focus or selected state: it is
neutral by design. Shared controls apply `focus`, `accent`, `accent-soft`, and
`selection-soft` explicitly. The red private identity ring is a brand mark token and is never
used for navigation, form focus, progress, or integrity status.

Do not accept dynamic color automatically for private and public surfaces. It could weaken identity consistency, contrast, real/decoy equivalence, or screenshot-review predictability. Dynamic color requires a separate ADR and security/design review.

### 25.3 Component ownership

Shared Compose owns:

- token application;
- navigation state, commands, and common screen content;
- media grid and album components;
- unlock explanatory content;
- settings and progress presentation;
- common privacy and integrity surfaces.

Native shells own:

- platform chrome: UIKit navigation/tab bars on iOS, Compose controls with
  Android-rendered glass on Android;
- BiometricPrompt / LocalAuthentication UI;
- system pickers;
- share/save destinations;
- permission prompts;
- task/scene privacy integration;
- native media output and platform-only accessibility details.

### 25.4 Platform divergence

Permitted differences:

- back gesture and app-bar affordances;
- sheet detents;
- system typography fallback;
- native context menus;
- keyboard and pointer conventions;
- platform authentication wording controlled by the OS;
- iOS toolbar placement versus Android top/bottom actions.

Forbidden divergence:

- different real/decoy styling;
- different integrity semantics;
- different plaintext-export disclosure;
- different destructive scope terminology;
- different token meaning.

### 25.5 Insets and edge-to-edge

- content consumes safe areas/system bars intentionally;
- media viewer is edge-to-edge;
- fields and primary actions never hide under IME or home indicator;
- bottom navigation includes system inset;
- privacy cover fills the entire scene/window, including system-bar-adjacent area where possible.

### 25.6 Platform glass and shared content

The vault uses the same content, state, and actions on both platforms. iOS
chrome uses a UITabBarController with one UINavigationController per destination
and distinct Compose content controllers for album and viewer frames. UIKit
commits common navigation only after a completed native pop; cancellation
keeps the current page and viewer. iOS 26 and later supply Liquid Glass,
while earlier supported systems use their native appearance. Android chrome
uses Haze 2 with an explicitly selected, session-scoped content source. API 33
and later support shader optics; older supported versions use reduced effects
or an opaque material. Glass does not require increasing minimum OS versions.

Chrome may differ in material and placement, but must preserve every action,
selection state, accessible label, and the Lock now / Lock and hide gesture.
There is one authoritative navigation state; native controls dispatch the same
commands as common content. On iOS, selection actions occupy the native
navigation controller toolbar, replacing the tab bar until Clear selection
restores it. The count and Clear selection remain in the navigation bar. Viewer
Back and Info use the native navigation bar; favorite,
export, tags and trash/restore commands use the native toolbar. The Compose
media pager, zoom, player, details and operation notices remain shared. A direct
Lock control remains visible when Viewer controls hide or ordinary actions are
busy. Retained native actions are invalidated when the current media item or
private presentation changes. Scroll containers inset their items around chrome
while their background may extend beneath it. Fields and controls remain
unobscured by bars or the keyboard.

Glass is confined to navigation and floating controls. Authentication,
recovery, privacy covers, and locked/public transitions remain opaque. Remove
native chrome, retained input, effect layers, and private accessibility content
when the private screen is disposed. A blur or glass frame never substitutes
for a privacy cover. Respect reduced transparency, reduced motion, contrast,
and platform font scaling.

---

## 26. Component behavior summary

### Buttons

- primary: one per decision surface;
- secondary: neutral outline or raised surface;
- destructive: reserved for irreversible or externally consequential action;
- text button: tertiary action only;
- loading button retains width and label context;
- disabled state remains readable and explains prerequisites where necessary.

### Fields

- persistent label where ambiguity is costly;
- helper/error text reserves layout space when feasible;
- password reveal is explicit and accessible;
- clipboard actions for secrets are deliberate;
- autofill/password-manager policy is documented per field.

### Chips and segmented controls

- chips filter or represent optional compact state;
- segmented controls switch views of one conceptual dataset;
- neither replaces bottom navigation;
- selected state uses geometry and semantics, not only tint.

### Sheets and dialogs

Use sheet for contextual actions and progressive detail. Use dialog for short, high-consequence decisions. Use full-screen flow for recovery, migration, onboarding, and complex import/export.

### Snackbars

Security-relevant actionable errors remain visible until dismissed or acted upon. Routine confirmations may time out. Snackbar text never includes private filenames unless already visible and necessary.

A security notice follows the user into the viewer and back. Opening an item, closing the viewer, or starting another action does not remove it. Only a newer notice replaces it, and a lock removes it with the rest of the session. A notice that only sends the user to a Settings banner, such as the unlock-time line about a sync stop, goes away when Settings opens, because the banner there says the same and stays.

---

## 27. Content and voice

Chur copy is:

- direct;
- factual;
- calm;
- consequence-aware;
- free of military/security hype;
- precise about local versus external copies.

Prefer:

```text
Unable to unlock
Try again or use recovery.
```

Avoid:

```text
Access denied: invalid cryptographic secret!
```

Prefer:

```text
Move to Trash?
Chur keeps this item for 30 days so you can restore it.

Delete permanently?
This removes Chur's local key and encrypted object. Copies exported elsewhere are not affected.
```

Avoid:

```text
Permanently shred file
```

Prefer:

```text
Item could not be verified
```

Avoid:

```text
Security breach detected
```

---

## 28. Do and do not

### Do

- let media carry color;
- use near-monochrome surfaces and one accent;
- use hairlines before shadows;
- maintain 48dp shared touch targets;
- cover private content before animation;
- make real and decoy visually identical;
- distinguish range playback from full verification in copy where relevant;
- explain plaintext export and recovery loss semantics;
- add panes on large screens instead of giant cards;
- use native authentication, picker, and share UI;
- test large text, RTL, screen readers, keyboard, and reduced motion;
- make every loading and error state privacy-safe.

### Do not

- use locks, shields, fingerprints, or runes as repeated decoration;
- put gradients behind authentication or media;
- style primary buttons as oversized web-marketing pills;
- store private state in previews, screenshots, navigation restoration, or logs;
- differentiate real and decoy through UI;
- use dynamic color without a separate decision;
- rely on color alone;
- claim secure erase, universal screenshot prevention, or undetectable hidden storage;
- create fake system prompts;
- show stale thumbnails during session transitions;
- make every card elevated;
- let agents invent new colors or radii for one screen.

---

## 29. Design-agent implementation prompt

Use the following as a baseline for design or coding agents:

```text
Implement this Chur screen in Kotlin Multiplatform and Compose Multiplatform.

Use DESIGN.md as the source of truth for presentation only. Resolve every other conflict with the authority hierarchy in docs/README.md: byte-exact format specifications first, then accepted ADRs, then the focused security, interop, assurance, sync, and product specifications, then docs/CRYPTOGRAPHY.md, then docs/ARCHITECTURE.md.

Behavior this screen must present but does not define is owned by:
- docs/product/DISCREET_MODE.md — public shell, session gate, and external surfaces;
- docs/security/PLAINTEXT_LIFECYCLE.md — when plaintext may exist and when it is destroyed;
- docs/ERROR_MODEL.md — stable error identities, redaction, and retry behavior;
- docs/ARCHITECTURE.md — ownership, sessions, and lock lifecycle.

Constraints:
- KMP/CMP owns shared UI and state presentation.
- Native Android/iOS APIs remain responsible for authentication, pickers, sharing, and task/scene privacy.
- Rust remains authoritative for private data, integrity, sessions, and object state.
- Use Chur semantic tokens; do not introduce local hex colors, spacing, radii, or typography.
- Keep the UI monochrome and let media provide color.
- Maintain at least 48dp shared touch targets and platform accessibility semantics.
- Support compact, medium, and expanded layouts.
- Cover private content before any lock/background animation.
- Do not expose real/decoy identity, private filenames in public state, cryptographic details, or secret values.
- Include loading, empty, error, locked, large-text, reduced-motion, and screen-reader states.
- Use platform-native authentication, picker, and share surfaces instead of drawing imitations.
```

Screen-specific prompts must add:

- target destination and width classes;
- state model;
- security consequences;
- expected platform divergence;
- accessibility labels;
- screenshot-test cases.

---

## 30. Design QA matrix

Every feature PR affecting UI should cover applicable rows:

| Area | Required checks |
|---|---|
| Themes | light, dark, media mode |
| Width | compact, medium, expanded, landscape/foldable where relevant |
| Text | default, 130%, 160%, 200% |
| Locale | English, Russian, Georgian, RTL sample, long-string sample |
| Input | touch, keyboard, pointer where supported |
| Accessibility | TalkBack, VoiceOver, focus order, content descriptions, contrast |
| Motion | normal and reduced motion |
| Session | public locked, unlocking, unlocked, locking, process restoration |
| Identity | real and decoy visual equivalence |
| Privacy | app switcher, notifications, screenshot/capture policy, stale cache |
| Data | loading, empty, large library, missing preview, corrupt/quarantined item |
| Operations | import, cancel, commit, export, failure, cleanup |
| Platform | Android native shell and iOS native shell |

Screenshot/golden tests should never commit genuine private user data. Use deterministic synthetic fixtures.

---

## 31. Design decisions still requiring ADR or prototype

No item in this list blocks Phase 1. An item that did block it has been decided, or moved to the document that owns it, and is recorded under "Closed" below.

1. Whether custom Geist fonts are bundled or only used as optional Latin display fonts.
2. Dynamic color policy.
3. Shared-element media transitions versus simpler privacy-first navigation.
4. Screenshot/capture warning behavior on iOS.
5. Local-AI search presentation beyond the v1 query surface.
6. Live Photo, RAW pair, spatial media, and compound-object badges.
7. Public and decoy sample-content onboarding.
8. Tablet three-pane breakpoints.
9. Exact semantic colors after contrast testing on real displays.
10. Haptic policy.
11. Design-token code generation and linting.

### Closed

| Was | Now |
| --- | --- |
| Primary launcher icon | Silver mirror charm repelling a horned spirit on charcoal; `apps/iosApp/ChurMirror.icon` and `art/app-icon/` |
| Alternate launcher/icon policy on both platforms | [ADR-0070](docs/adr/0070-public-utilities-and-configured-entry.md) |
| Public shell shipped at launch | Notes, fixed by [`ROADMAP.md`](ROADMAP.md) Phase 1 |
| Compact navigation destinations and import placement | §10.1 |
| Library grid density and adaptive column algorithm | §11.1 |
| Multi-window and multi-scene behavior | one runtime and one session per process, [`docs/interop/FFI_CONTRACT.md`](docs/interop/FFI_CONTRACT.md) §8.1 |
| Recovery mnemonic/QR visual encoding | [`docs/security/RECOVERY.md`](docs/security/RECOVERY.md) §2 |
| Background operation presentation while locked | §21, Locked background work |
| Exact owner access gesture and discoverability model | decided in [`docs/product/DISCREET_MODE.md`](docs/product/DISCREET_MODE.md), "The v1 decision": a documented visible route and no secret gesture. The panic gesture is decided in the same document, "The panic gesture": a long press on the lock control, with a matching accessibility action |
| Search presentation, v1 query surface | [`docs/format/CATALOG_SCHEMA_V1.md`](docs/format/CATALOG_SCHEMA_V1.md) §16 |

---

## 32. References

This document is an original adaptation informed by:

- [awesome-design-md](https://github.com/VoltAgent/awesome-design-md) — the `DESIGN.md` convention and machine-readable-plus-rationale structure;
- [Vercel design analysis](https://getdesign.md/vercel/design-md) — monochrome precision, typography, spacing, hairlines, and restrained elevation;
- [Vercel-inspired DESIGN.md source](https://github.com/VoltAgent/awesome-design-md/blob/main/design-md/vercel/DESIGN.md);
- [Geist](https://github.com/vercel/geist-font);
- [Android accessibility guidance](https://developer.android.com/guide/topics/ui/accessibility/apps);
- [WCAG 2.2](https://www.w3.org/TR/WCAG22/);
- [Apple privacy and human-interface guidance](https://developer.apple.com/design/human-interface-guidelines/privacy).

The references guide presentation and documentation structure. Chur's security behavior, product model, KMP implementation constraints, real/decoy equivalence, and privacy lifecycle come from the project's own architecture.

---

## 33. Summary

Chur uses a calm, media-first visual system built from:

```text
near-monochrome precision
+ user media as primary color
+ one boundary accent
+ strict typography
+ a 4dp rhythm
+ hairlines before shadows
+ adaptive Compose layouts
+ native platform behavior
+ explicit privacy and integrity states
```

The public shell must be credible. The private vault must be quiet and efficient. Real and decoy identities must be visually indistinguishable. Locking must remove private content before motion. Recovery and export must explain consequences precisely. Android and iOS should feel native without becoming separate products.

When decoration conflicts with clarity, clarity wins. When convenience conflicts with privacy, privacy wins. When a shared abstraction conflicts with platform accessibility, accessibility wins.
