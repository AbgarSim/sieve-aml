"""Shaded relief for the Sanctions watch map, drawn in the Mercator projection the map uses.

Run once by hand (the output is committed): it reads Terrain Tiles (terrarium encoding, zoom 4) from the
AWS open data bucket elevation-tiles-prod, shades the land and sea floor from the north-west, and writes a
grey JPEG where mid grey (128) is flat. The map lays it over the countries with a soft-light blend, so the
choropleth colours keep their meaning and the mountains and ocean ridges show through.

  python3 -I scripts/relief.py <tiles dir> <out dir>      tiles as <z>-<x>-<y>.png, see the README in public/relief/

Two images: relief-0.jpg centred on Greenwich (desktop), relief-40.jpg centred on 40°E (phones, as the map turns there).
"""
import math, os, sys
import numpy as np
from PIL import Image, ImageFilter

Z, T = 4, 256


def mosaic(tiles):
    n = 1 << Z
    im = np.zeros((n * T, n * T), dtype=np.float32)
    for x in range(n):
        for y in range(n):
            a = np.asarray(Image.open(os.path.join(tiles, f'{Z}-{x}-{y}.png')).convert('RGB'), dtype=np.float32)
            im[y * T:(y + 1) * T, x * T:(x + 1) * T] = a[..., 0] * 256 + a[..., 1] + a[..., 2] / 256 - 32768
    return im


def equirect(merc, w=4096, h=2048):
    """Web Mercator mosaic to longitude/latitude, latitudes beyond 85° repeated from the edge."""
    size = merc.shape[0]
    lon = (np.arange(w) + 0.5) / w * 360 - 180
    lat = 90 - (np.arange(h) + 0.5) / h * 180
    lat = np.clip(lat, -85.05, 85.05)
    x = ((lon + 180) / 360 * size).astype(int).clip(0, size - 1)
    y = ((1 - np.log(np.tan(np.radians(lat)) + 1 / np.cos(np.radians(lat))) / math.pi) / 2 * size).astype(int).clip(0, size - 1)
    return merc[y[:, None], x[None, :]]


def shade(dem, exaggerate=22.0):
    """Hillshade lit from the north-west, plus a softer light from the north, on a longitude/latitude grid."""
    h, w = dem.shape
    lat = np.radians(90 - (np.arange(h) + 0.5) / h * 180)
    metres = 2 * math.pi * 6371000 / w
    dx = metres * np.maximum(np.cos(lat), 0.05)[:, None]
    gy, gx = np.gradient(dem * exaggerate)
    gx = gx / dx
    gy = gy / metres
    slope = np.arctan(np.hypot(gx, gy))
    aspect = np.arctan2(-gy, gx)
    def light(az, alt):
        az, alt = math.radians(360 - az + 90), math.radians(alt)
        return np.sin(alt) * np.cos(slope) + np.cos(alt) * np.sin(slope) * np.cos(az - aspect)
    s = 0.7 * light(315, 40) + 0.3 * light(0, 55)
    flat = 0.7 * math.sin(math.radians(40)) + 0.3 * math.sin(math.radians(55))
    rel = s - flat
    sea = dem < 0
    rel[sea] *= 0.18  # the sea floor stays quiet
    return rel


def mercator(rel, centre, size=2400):
    """The shade in Mercator, covering the square d3.geoMercator draws for the whole sphere (latitudes to ±85.05°)."""
    X = ((np.arange(size) + 0.5) / size * 2 - 1) * math.pi
    Y = (1 - (np.arange(size) + 0.5) / size * 2) * math.pi
    lon = (np.degrees(X) + centre + 180) % 360 - 180
    lat = np.degrees(2 * np.arctan(np.exp(Y)) - math.pi / 2)
    h, w = rel.shape
    xi = ((lon + 180) / 360 * w).astype(int).clip(0, w - 1)
    yi = ((90 - lat) / 180 * h).astype(int).clip(0, h - 1)
    return rel[yi[:, None], xi[None, :]]


def write(rel, path):
    g = np.clip(128 + rel * 330, 0, 255).astype(np.uint8)
    Image.fromarray(g, 'L').filter(ImageFilter.GaussianBlur(0.7)).save(path, quality=82, optimize=True, progressive=True)


if __name__ == '__main__':
    tiles, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    rel = shade(equirect(mosaic(tiles)))
    for c in (0, 40):
        write(mercator(rel, c), os.path.join(out, f'relief-{c}.jpg'))
    print('relief written to', out)
