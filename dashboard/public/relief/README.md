# Shaded relief for the Sanctions watch map

`relief-0.jpg` (centred on Greenwich) and `relief-40.jpg` (centred on 40°E, the phone view) are grey shaded relief in the
Mercator projection the map uses (latitudes to ±85.05°): mid grey is flat, lighter faces the light from the north-west, darker faces away. The map lays
them over the countries with a soft-light blend.

Made with `dashboard/scripts/relief.py` from Terrain Tiles (terrarium encoding, zoom 4) in the AWS open data bucket
`elevation-tiles-prod`. Terrain Tiles combine public sources (among them SRTM, GMTED2010 and ETOPO1); see
https://github.com/tilezen/joerd/blob/master/docs/attribution.md for the attribution they ask for.

To rebuild:

    mkdir -p tiles && for x in $(seq 0 15); do for y in $(seq 0 15); do
      curl -sS -o tiles/4-$x-$y.png https://s3.amazonaws.com/elevation-tiles-prod/terrarium/4/$x/$y.png; done; done
    python3 -I scripts/relief.py tiles public/relief
