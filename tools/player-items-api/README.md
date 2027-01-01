# Player Items, cosmetics and cape test API

Minimal Node.js file server for the Client Minecraft 1.8.9 port. It discovers cosmetics from the slot folders and serves either an animated GIF cape or a static PNG cape.

## Run the API

Requires Node.js 18 or newer. No npm dependencies are needed.

    cd tools/player-items-api
    npm start

The API listens on http://127.0.0.1:3000.

## Point the Minecraft client at it

From the repository root, in a second PowerShell window:

    $env:JAVA_TOOL_OPTIONS = "-Dplayer.models.url=http://127.0.0.1:3000"
    .\gradlew.bat runClient

The client requests /users/<player-name>.cfg for cosmetics and loads the shared cape from /capes.

To stop overriding the API URL in the current PowerShell window:

    Remove-Item Env:JAVA_TOOL_OPTIONS

## Directory layout

    public/
    ├── capes/
    │   ├── cape.png
    │   └── animated/
    │       └── cape.gif
    └── cosmetics/
        ├── body/
        ├── head/
        │   └── santa_hat/
        │       ├── model.cfg
        │       └── texture.png
        ├── leftArm/
        ├── rightArm/
        ├── leftLeg/
        └── rightLeg/

## Capes

- capes/animated/cape.gif is checked first. When present and valid, it is used instead of the PNG.
- capes/cape.png is the fallback when the GIF is missing or invalid.
- GIF frame delays and frame disposal are decoded. The animation loops continuously.
- A GIF with a 2:1 aspect ratio is treated as a complete Minecraft/OptiFine 64x32 cape atlas and its UV layout is preserved when resampled.
- A GIF with another aspect ratio is treated as cape artwork: the loader detects the artwork bounds relative to the background color and maps one stable crop to the front and back cape faces. The same crop is used for every frame to prevent animation jitter.
- High-resolution GIFs are supported; a 1100x850 artwork GIF with a black background and a portrait design is cropped to the design and fitted to the cape face instead of stretching the entire canvas.

The custom cape follows vanilla/OptiFine 1.8.x movement: chasing-position interpolation, body yaw, walking bob and sneaking tilt. The vanilla cape feature is replaced only while the custom cape is available and the player's cape model part is enabled.

## Cosmetics

Add one directory under a slot folder for each cosmetic:

    cosmetics/head/santa_hat/model.cfg
    cosmetics/head/santa_hat/texture.png
    cosmetics/body/angel_wings/model.cfg
    cosmetics/body/angel_wings/texture.png

A cosmetic is discovered when its directory contains model.cfg. Its optional texture is texture.png. The API assigns the parent directory as attachTo, so a head cosmetic defaults to head, an arm cosmetic defaults to its corresponding arm, and so on. An explicit attachTo inside the model is still respected.

Supported slots:

- body
- head
- leftArm
- rightArm
- leftLeg
- rightLeg

The API returns these items from GET /users/<nickname>.cfg. It does not expose a file-system listing endpoint; only files under public are served.

## Endpoints

- GET /health — health check and supported cosmetic slots.
- GET /users/<nickname>.cfg — dynamically discovers all cosmetics under public/cosmetics.
- GET /capes/animated/cape.gif — optional animated cape.
- GET /capes/cape.png — static cape fallback.
- GET /cosmetics/<slot>/<name>/model.cfg and optional texture.png — cosmetic files.

This server is intended for local development only. It has no authentication and assigns every discovered cosmetic to every valid nickname.