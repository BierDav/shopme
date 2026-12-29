# Shopme

The shopping list curls into an S. Its torn ends carry one checked item and one open item, both cut out of the paper so they stay visible in one color.

![Android layers and masks, iOS appearances and desktop icon at 180 and 48 pixels](platforms.png)

The preview shows the foreground over gray, an example Android theme in mint, and the transparent iOS dark icon over charcoal. The launcher supplies the masks and theme colors.

## Artwork

[logo-mark.svg](logo-mark.svg) defines the four paths in drawing order. The first is the entire silhouette, including the list cutouts. The other three color the folds. Keep the even-odd fill rule and the −11° rotation about (32, 32).

In [logo-wordmark.svg](logo-wordmark.svg) the ribbon is the S of the name. The other letters are outlines of [Google Sans Flex](https://github.com/google/fonts/tree/main/ofl/googlesansflex), the font of the app, at weight 700 with fully rounded ends. The typeface uses the [SIL Open Font License 1.1](https://github.com/google/fonts/blob/main/ofl/googlesansflex/OFL.txt). The SVGs require no installed fonts.

The app draws the wordmark itself in the colors of its theme, see [Wordmark.kt](../../shared/src/commonMain/kotlin/Wordmark.kt). Its launch screens start with the S alone, without the check mark: `launch_mark.xml` on Android and `LaunchMark.imageset` on iOS. Change all of them together.

Use [logo-wordmark.svg](logo-wordmark.svg) on light backgrounds, [logo-white.svg](logo-white.svg) on dark backgrounds and [logo-black.svg](logo-black.svg) for single-ink printing. [favicon.svg](favicon.svg) keeps the silhouette and center fold, omitting the small list details. [PNG exports](png/) include all six designs.

## App icons

The violet and lavender come from the Material 3 fallback palette. Warm peach separates the open item from the checked one. The wordmark uses only the violet.

| Layer | Mark | [App icon](logo-icon.svg) | iOS dark | iOS tinted |
|---|---|---|---|---|
| Background | Transparent | `#381E72` | Transparent | `#000000` |
| Silhouette | `#381E72` | `#906DD3` | `#7F67BE` | `#777777` |
| Center fold | `#9A82DB` | `#D0BCFF` | `#B69DF8` | `#C3C3C3` |
| Checked item | `#6750A4` | `#FFFBFE` | `#EADDFF` | `#FFFFFF` |
| Open item | `#CB415F` | `#FFB595` | `#FFB595` | `#DEDEDE` |

- **Android** uses a 108 dp viewport. Scale by 0.9 about (32, 32) and translate by (22, 22) to center the mark within the 66 dp safe circle. Use only the first path in white for the monochrome layer.
- **iOS** uses the app icon placement with square corners at 1024 × 1024. Export the default in opaque RGB, dark in RGBA and tinted in grayscale.
- **Desktop** uses [the 512 px icon](png/logo-icon-512.png) with transparent corners.
