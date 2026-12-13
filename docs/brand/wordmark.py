"""Draws the Sieve AML lockup (shield + wordmark) as SVG paths, so it renders the same everywhere.

    pip install fonttools
    python3 docs/brand/wordmark.py docs SpaceGrotesk-Bold.ttf SpaceMono-Regular.ttf

Fonts: Space Grotesk Bold and Space Mono Regular (SIL Open Font License), from Google Fonts.
"""
import sys
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

SG = sys.argv[2] if len(sys.argv) > 2 else 'SpaceGrotesk-Bold.ttf'
SM = sys.argv[3] if len(sys.argv) > 3 else 'SpaceMono-Regular.ttf'

def text_paths(font_file, text, size, x, baseline, tracking):
    f = TTFont(font_file); gs = f.getGlyphSet(); cmap = f.getBestCmap(); upm = f['head'].unitsPerEm
    s = size / upm; out = []; cx = x
    for ch in text:
        g = cmap[ord(ch)]; pen = SVGPathPen(gs)
        gs[g].draw(TransformPen(pen, (s, 0, 0, -s, cx, baseline)))
        out.append(pen.getCommands()); cx += gs[g].width * s + tracking
    return ' '.join(out), cx - tracking

def lockup(ink, sub, accent, out, outer='#042C53'):
    sieve, w1 = text_paths(SG, 'SIEVE', 132, 256, 178, 14)
    aml, w2 = text_paths(SM, 'AML', 50, 262, 252, 32)
    W = int(max(w1, w2) + 24)
    svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} 300" width="{W}" height="300" role="img" aria-label="Sieve AML">
  <title>Sieve AML</title>
  <g transform="translate(-176 -28) scale(0.85)">
    <path d="M340 40 L465 95 L465 225 Q465 305 340 360 Q215 305 215 225 L215 95 Z" fill="{outer}"/>
    <path d="M340 80 L430 118 L430 220 Q430 280 340 320 Q250 280 250 220 L250 118 Z" fill="#185FA5"/>
    <path d="M340 120 L395 142 L395 215 Q395 255 340 280 Q285 255 285 215 L285 142 Z" fill="#1D9E75"/>
    <line x1="295" y1="195" x2="385" y2="195" stroke="#E1F5EE" stroke-width="1.5" opacity="0.7"/>
  </g>
  <defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="{ink}"/><stop offset="1" stop-color="{accent}"/></linearGradient></defs>
  <path d="{sieve}" fill="url(#g)"/>
  <rect x="258" y="206" width="{w1 - 258:.0f}" height="3" fill="{accent}" opacity="0.85"/>
  <path d="{aml}" fill="{sub}"/>
</svg>
'''
    open(out, 'w').write(svg)

lockup('#042C53', '#185FA5', '#1D9E75', sys.argv[1] + '/sieve-aml-wordmark-light.svg')
lockup('#E6EDF3', '#7FB3E6', '#2FBF8F', sys.argv[1] + '/sieve-aml-wordmark-dark.svg', outer='#0E4275')
