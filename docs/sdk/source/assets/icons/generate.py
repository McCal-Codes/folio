#!/usr/bin/env python3
"""Draws the icons for Folio's own theme packages.

One rounded tile per theme with a white glyph that shows what it does. The SVG is the source; ImageMagick rasterises it
to the PNG the source publishes. Re-run after editing a glyph:

    python3 docs/sdk/source/assets/icons/generate.py

The eight tweaks are drawn in McCal-Codes/folio-tweaks (artwork/generate.py) and copied here by
tools/sync-bundled-tweaks.py: don't draw them again here.

Requires ImageMagick (`brew install imagemagick`). The PNGs are checked in, so a build never needs it.
"""

import pathlib
import subprocess

SIZE = 192
HERE = pathlib.Path(__file__).parent

# id -> (top color, bottom color, glyph)
# Colors are the iOS system set Folio uses everywhere else, one hue per package, darker at the bottom.
ICONS = {
    "theme-classic": ("#9BA0A8", "#5C626B", """
        <rect x="38" y="38" width="52" height="52" rx="14" fill="#fff"/>
        <rect x="102" y="38" width="52" height="52" rx="14" fill="#fff" opacity=".75"/>
        <rect x="38" y="102" width="52" height="52" rx="14" fill="#fff" opacity=".75"/>
        <rect x="102" y="102" width="52" height="52" rx="14" fill="#fff" opacity=".55"/>
    """),
    "theme-clear": ("#8FD3FF", "#3AA0E0", """
        <rect x="34" y="34" width="124" height="124" rx="34" fill="#fff" opacity=".28"/>
        <rect x="56" y="56" width="80" height="80" rx="24" fill="#fff" opacity=".85"/>
        <circle cx="132" cy="60" r="16" fill="#fff"/>
    """),
    "theme-dark": ("#3A3A3C", "#1C1C1E", """
        <path d="M120 40a56 56 0 1 0 40 96 64 64 0 0 1-40-96Z" fill="#fff"/>
        <circle cx="140" cy="62" r="5" fill="#fff" opacity=".8"/>
        <circle cx="158" cy="86" r="3.5" fill="#fff" opacity=".6"/>
    """),
    "theme-tinted": ("#C38BFF", "#7B3FD1", """
        <path d="M96 32c26 30 42 50 42 68a42 42 0 0 1-84 0c0-18 16-38 42-68Z" fill="#fff"/>
        <circle cx="96" cy="104" r="16" fill="#7B3FD1" opacity=".55"/>
    """),
}

GLYPH_SCALE = 1.0


def svg(top: str, bottom: str, glyph: str, uid: str = "i") -> str:
    """The tile in its section's color, shaded from `top` to `bottom`, with a soft highlight along the top edge, a hairline
    around it, and the glyph lifted off it by a shadow. The glyph is scaled about the tile's center. Needs a renderer that
    draws gradients and filters: ImageMagick does when it has librsvg (`brew install imagemagick librsvg`)."""
    shift = 96 * (1 - GLYPH_SCALE)
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{SIZE}" height="{SIZE}" viewBox="0 0 192 192">
  <defs>
    <linearGradient id="t-{uid}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{top}"/><stop offset="1" stop-color="{bottom}"/></linearGradient>
    <linearGradient id="h-{uid}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".38"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></linearGradient>
    <filter id="s-{uid}" x="-20%" y="-20%" width="140%" height="150%"><feDropShadow dx="0" dy="5" stdDeviation="5" flood-color="#000" flood-opacity=".28"/></filter>
    <clipPath id="c-{uid}"><rect width="192" height="192" rx="44"/></clipPath>
  </defs>
  <rect width="192" height="192" rx="44" fill="url(#t-{uid})"/>
  <g clip-path="url(#c-{uid})"><ellipse cx="96" cy="-30" rx="140" ry="92" fill="url(#h-{uid})"/></g>
  <g filter="url(#s-{uid})"><g transform="translate({shift:.1f} {shift:.1f}) scale({GLYPH_SCALE})">
    {glyph.strip()}
  </g></g>
  <rect x=".75" y=".75" width="190.5" height="190.5" rx="43.5" fill="none" stroke="#fff" stroke-opacity=".28" stroke-width="1.5"/>
</svg>
"""


def main() -> None:
    for name, (top, bottom, glyph) in ICONS.items():
        source = HERE / f"{name}.svg"
        source.write_text(svg(top, bottom, glyph, name))
        subprocess.run(
            ["magick", "-background", "none", str(source), "-resize", f"{SIZE}x{SIZE}", str(HERE / f"{name}.png")],
            check=True,
        )
        print("wrote", name + ".png")


if __name__ == "__main__":
    main()
