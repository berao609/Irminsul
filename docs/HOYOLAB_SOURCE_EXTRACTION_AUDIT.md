# HoYoLAB Source Extraction Audit

**Status:** Re-extraction completed against the current committed source set. App behavior and screen layouts were not changed.

**Repository snapshot:** `berao609/Irminsul-codex`, branch `main`, commit `1524efb88ac27974651a111bc3ac3e859b3fb7ed` (2026-11-29).

## 1. Current HTML capture inventory

| Capture | Bytes | Git blob SHA |
|---|---:|---|
| `docs/calc-home.html` | 200,618 | `a00099186f81f3b6e42c12e2f3a35a21793518d3` |
| `docs/calc-char-select.html` | 243,390 | `2627e0778772328d0961a2c3e82b16cae5909e45` |
| `docs/calc-char-matts.html` | 231,435 | `281385276cf3dcbe6cfcba16979e927c5c7038c2` |
| `docs/calc-weap-select.html` | 403,290 | `07e0ad08d4a3e74cb5574795e95cc818d8fc2f3c` |
| `docs/weap-calc-matts.html` | 160,991 | `143ae4f9a94f1bcf92675d4726a4e6ff4e79d387` |
| `docs/battle-chro.html` | 229,185 | `fd14a460c7a5a7c2cf605f98f7c720213478c5dd` |
| `docs/char-roster.html` | 259,267 | `c438e0104b31fa28ce3fe707c6d3f28f41f3f852` |
| `docs/char-view.html` | 186,409 | `e2ad19c35de80d8d33553a7b67dbf3615bfe4cc4` |
| `docs/explo.html` | 176,969 | `e548b0e1405bd00b6863a1152b4a97cab8b55e05` |
| `docs/abyss.html` | 271,821 | `702837e4cbee2734d747d5dce3105e4b7b2b1252` |
| `docs/theater.html` | 236,821 | `07d111235c9237a325e0dfc9a5242a9b92953987` |
| `docs/stygian.html` | 149,451 | `275fb4cdb444092bca5d91d395ccd4962b54f632` |

All 12 captures were inspected. None contains the literal `[object Promise]`.

## 2. CSS files actually present on main

| File | Bytes | Git blob SHA | Rules | Custom properties | `[object Promise]` |
|---|---:|---|---:|---:|---:|
| `docs/calc-all.css` | 2,927,808 | `5c0fe5e9a749337a708fe7eb9ef5172619de0990` | 13,222 | 196 | 0 |
| `docs/batt-chronicle-all.css` | 1,604,570 | `a251f4d893acf330e6822a469e6a9f591b7eeee4` | 5,461 | 206 | 0 |
| `docs/m_55ae43ba.css` | 113,102 | `c7cf50e27b1007d9e78697731155ed67659535f9` | 1,145 | 56 | 0 |

The three CSS files passed structural brace-balance checks. The two aggregate files were read as raw Git blobs so their full contents, not truncated file previews, were inspected.

### Important filename correction

The four filenames in the earlier warning — `hoyolab-calc-all.css`, `char-roster.css`, `explo.css`, and `game-modes.css` — are **not present anywhere in the current `main` tree**. The current committed aggregate files are `calc-all.css` and `batt-chronicle-all.css`. I did not rename or copy them into misleading aliases.

## 3. CSS-to-HTML coverage checks

Class matching decoded CSS escape sequences before comparing stylesheet selectors with classes used by the HTML captures.

| Source group | Unique HTML class tokens | Matched by aggregate CSS | Coverage |
|---|---:|---:|---:|
| Calculator (5 captures) | 318 | 285 | 89.6% |
| Battle Chronicle (7 captures) | 821 | 783 | 95.4% |

These percentages are selector/class-name coverage checks, not proof that every selector is active at runtime. Unmatched classes include dynamic, vendor, and state-specific names; they remain unverified rather than being assigned guessed styles.

## 4. Re-extracted inline CSS and HTML evidence

Across the 12 HTML captures:

- 273 `<style>` blocks; 30 unique block contents after deduplication.
- 815 CSS rules across those unique inline style blocks.
- 625 unique selectors, 249 CSS property names, and 922 distinct property/value pairs in the deduplicated inline style blocks.
- 726 inline `style` attributes; 113 unique attribute values.
- 82 distinct color literals in the extracted inline CSS declaration set.
- No `[object Promise]` placeholder in any HTML capture.

### Verified `--gpx` scale

Every one of the 12 captures sets the root HTML style to:

```css
font-size: 104.8px;
--gpx: 0.01rem;
```

At that captured root font size, `1 --gpx = 1.048 CSS px`. The existing Android policy of `1 --gpx = 1.dp/1.sp` remains the approved native adaptation; it is not a literal conversion of the captured CSS pixel size.

The aggregate CSS files reference `var(--gpx)` extensively but do not define it themselves. The root HTML style supplies the variable. This corrects the older five-file extraction's statement that `--gpx` was undefined; that statement only described its earlier source subset.

## 5. Token findings

The valid aggregate stylesheets confirm the following recurring source roles:

- **Typography:** common `--gpx` font-size coefficients include 10, 12, 14, 16, 18, 20, and 22; observed weights include 400, 500, 600, and 700. Line-height values are contextual and include 10, 12, 14, 16, 18, 20, 22, 24, 26, 28, 32, and 40.
- **Spacing:** recurring gap/padding/margin coefficients include 2, 4, 6, 8, 10, 12, 16, 20, and 24. Larger dimensions are component-specific and must not be promoted to global spacing tokens solely because they occur in CSS.
- **Radii:** common values include 2, 4, 6, 8, 10, 12, 16, and 20; pill values use very large sentinel radii.
- **Calculator palette:** the source contains the dark blue/slate surfaces `#0C0F1D`, `#1B1D2A`, `#242734`, and `#343746`; blue accent `#657EF8`; success `#57D9AD`; information `#4EA4DC`; warm highlight `#ECE5D8`; and five-star gold `#FFCC33`.
- **Battle Chronicle:** the captures support warm-neutral surfaces and HoYoLAB gold, including `#2A2A2A`, `#333333`, `#2C323D`, and `#D3BC8E`. Theater's orange accent `#F39001` is directly present in the captured source.

### Existing Kotlin palette cross-check

The feature-specific literals in `CodexThemeColors.kt` were checked against the matching aggregate CSS plus their HTML style blocks:

| Palette | Exact literal matches | Not found as source literals |
|---|---:|---|
| Calculator | 19 / 21 | `#238B6B`, `#287EAF` |
| Battle Chronicle | 9 / 10 | `#B9A98E` |
| Game modes | 10 / 12 | `#927EDE`, `#3B2A43` |

Unmatched values are not necessarily wrong, but they are not verified as literal CSS tokens by this source set. Keep them labelled as contextual/native choices unless separate screenshot or source evidence is recorded. Global Material palettes and Genshin element/rarity semantic palettes are intentionally outside this source-color comparison.

## 6. Remaining source gaps

The 12 captures reference 35 unique stylesheets: 34 relative paths and one absolute Swiper stylesheet. Of the relative references, only `m_55ae43ba.css` is retained as an individual source file. The other 33 original hashed CSS chunks are not present individually:

- Calculator chunks: `0_c60ed1e296fdb86c322a.css`, `bundle_228506e68fafe6180044.css`, `2_f30495eef4b8a0b265bc.css`, `5_f14f9c6be1ad39b6315f.css`, `21_8e68d862a90af9e73412.css`, `1_ea33908559983e99ad61.css`, `3_11c290e8e279fddff410.css`, `32_fb15c5140515274ddb24.css`, `34_f0e0d1af72bd3f327e76.css`, `4_1be36005140adda1a3cf.css`, `9_7cda53637da9cf62d890.css`, `18_e8c92eaeff210712511b.css`, `19_04e270758bd78a1c42e0.css`, `6_0306d5ff677e150fecd0.css`, `8_2a75ebae76fd64bb25f8.css`, `13_8eab13048c3f5c3e58f3.css`, `40_21ffd85942763330e2fc.css`, `39_acb7105c65e2cccbd3f2.css`, `42_44b9ccb25b0c30e4b725.css`, `41_4e6ef1256df7fac19897.css`, `11_9cfa531007613665d5cd.css`, `23_146330ffbe16b1bf72fd.css`.
- Battle Chronicle chunks: `vendors_8baf589f.css`, `r_m_ys_exploration_a87833e8.css`, `m_ys_act_calendar~m_ys_act_v5_4~r_m_ys_abyss~r_m_ys_all~r_m_ys_challenge~r_m_ys_fairy_tales_star~r_m~9589fd50_6ddee095.css`, `r_m_ys_challenge~r_m_ys_firearms~r_m_ys_index~r_m_ys_role_combat_tarot_f4803876.css`, `r_m_ys_challenge~r_m_ys_index~r_m_ys_role_combat_tarot_4a69e28c.css`, `r_m_ys_index_04ac53a8.css`, `r_m_ys_role_detail_b7036f06.css`, `r_m_ys_challenge_1b988b7b.css`, `r_m_ys_role_combat_a1568348.css`, `r_m_ys_abyss_ddd3ef06.css`, `r_m_ys_all_dadf2178.css`.

The committed aggregate CSS is suitable for high-confidence token extraction at the shared and common-component level. It does **not** replace missing per-route CSS chunks for exact page-specific cascade reconstruction. No browser `getComputedStyle` snapshot is present, so this audit does not claim complete computed-style recovery.

## 7. Conclusion

- The old `[object Promise]` CSS filenames are absent from current `main`.
- The current aggregate CSS files are real CSS, contain no Promise placeholders, and pass structural checks.
- Token extraction was rerun against all 12 HTML captures and the three committed CSS files.
- The source scale, palette matches, selector coverage, and missing CSS chunks are now explicitly documented.
- No Compose screen or runtime behavior was changed.