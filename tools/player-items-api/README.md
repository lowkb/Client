# Player Items, CEM cosmetics and cape test API

Minimal Node.js file server for the Client Minecraft 1.8.9 port. It serves legacy OptiFine Player Items, category/type based CEM cosmetics, and animated or static capes.

## Run the API

Requires Node.js 18 or newer. No npm dependencies are needed.

    cd tools/player-items-api
    npm start

The API listens on http://127.0.0.1:3000.

## Point the Minecraft client at it

From the repository root, in a second PowerShell window:

    $env:JAVA_TOOL_OPTIONS = "-Dplayer.models.url=http://127.0.0.1:3000"
    .\gradlew.bat runClient

The client requests /users/<player-name>.cfg, downloads the CEM catalog from /cosmetics/catalog.json, then loads each selected .jem/.jpm model and its texture.

To stop overriding the API URL in the current PowerShell window:

    Remove-Item Env:JAVA_TOOL_OPTIONS

## Directory layout

    public/
    ├── capes/
    │   ├── cape.png
    │   └── animated/
    │       └── cape.gif
    └── cosmetics/
        ├── catalog.json
        ├── head/
        │   └── santa_hat/
        │       ├── model.jem
        │       ├── model.cfg          # optional legacy Player Items model
        │       ├── texture.png
        │       └── hat_part.jpm       # optional reusable CEM part
        ├── body/
        ├── leftArm/
        ├── rightArm/
        ├── leftLeg/
        └── rightLeg/

## CEM cosmetic catalog

The catalog separates a **slot/category** (where a cosmetic attaches) from a **type/id** (which cosmetic is selected). Add new entries to `public/cosmetics/catalog.json`:

```json
{
  "version": 1,
  "categories": [
    {
      "id": "head",
      "name": "Head",
      "cosmetics": [
        {
          "id": "santa_hat",
          "name": "Santa Hat",
          "model": "cosmetics/head/santa_hat/model.jem",
          "texture": "cosmetics/head/santa_hat/texture.png"
        }
      ]
    },
    {
      "id": "body",
      "name": "Body",
      "cosmetics": []
    }
  ]
}
```

Supported category IDs are `head`, `body`, `leftArm`, `rightArm`, `leftLeg`, and `rightLeg`. Cosmetic IDs only need to be unique inside their category. The paths in the catalog are relative to `public/`.

The player configuration selects cosmetics by category and type:

```json
{
  "cosmetics": [
    { "category": "head", "type": "santa_hat", "active": true },
    { "category": "body", "type": "angel_wings", "active": true }
  ]
}
```

The test API currently equips every valid entry in the catalog for every nickname. A production API can return a different `cosmetics` array per player. Existing `items[]` entries using `model.cfg` remain supported.

### CEM model files

- `.jem` is the cosmetic's main model file. It uses OptiFine's `models[]`, `part`, `attach`, `scale`, and optional `animations` fields.
- `.jpm` contains a reusable part model and is referenced from a JEM entry using `"model": "hat_part.jpm"`. References are resolved relative to the JEM file.
- The model supports boxes, sprites, nested submodels, `textureOffset`, per-face UV rectangles, `textureSize`, `invertAxis`, `mirrorTexture`, `translate`, `rotate`, `sizeAdd`, and `sizesAdd`.
- CEM part names are mapped to the matching player anchor (head, body, arms, and legs). If a model entry omits `part`, its catalog category is used as the default anchor.
- CEM animation expressions are not evaluated yet. Geometry and hierarchy are loaded as static cosmetics; animated CEM expressions need a separate animation-expression implementation.

## Legacy Player Items cosmetics

For compatibility, old cosmetics can still be placed in slot directories:

    cosmetics/head/legacy_hat/model.cfg
    cosmetics/head/legacy_hat/texture.png

A legacy cosmetic is discovered when its directory contains `model.cfg`. Its parent directory becomes `attachTo` unless the model explicitly overrides it.

## Capes

- `capes/animated/cape.gif` is checked first. When present and valid, it is used instead of the PNG.
- `capes/cape.png` is the fallback when the GIF is missing or invalid.
- GIF frame delays and frame disposal are decoded. The animation loops continuously.
- A GIF with a 2:1 aspect ratio is treated as a complete Minecraft/OptiFine 64x32 cape atlas and its UV layout is preserved when resampled.
- A GIF with another aspect ratio is treated as cape artwork: the loader detects the artwork bounds relative to the background color and maps one stable crop to the front and back cape faces. The same crop is used for every frame to prevent animation jitter.
- High-resolution GIFs are supported; a 1100x850 artwork GIF with a black background and a portrait design is cropped to the design and fitted to the cape face instead of stretching the entire canvas.

The custom cape follows vanilla/OptiFine 1.8.x movement: chasing-position interpolation, body yaw, walking bob and sneaking tilt. The vanilla cape feature is replaced only while the custom cape is available and the player's cape model part is enabled.

## Endpoints

- GET /health — health check and supported cosmetic slots.
- GET /users/<nickname>.cfg — player cosmetics configuration (legacy `items[]` plus CEM `cosmetics[]`).
- GET /cosmetics/catalog.json — CEM category/type catalog.
- GET /cosmetics/... — model, part and texture files under `public/cosmetics`.
- GET /capes/animated/cape.gif — optional animated cape.
- GET /capes/cape.png — static cape fallback.

This server is intended for local development only. It has no authentication and equips every valid catalog cosmetic to every valid nickname.
