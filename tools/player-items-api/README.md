# Player Items test API

Minimal Node.js file server for the Client 1.8.9 Player Items loader. It assigns a test cape and a Santa hat to every valid Minecraft nickname.

## Run the API

Requires Node.js 18 or newer. No npm dependencies are needed.

```powershell
cd tools/player-items-api
npm start
```

The API listens on `http://127.0.0.1:3000`.

## Point the Minecraft client at it

From the repository root, in a second PowerShell window:

```powershell
$env:JAVA_TOOL_OPTIONS = "-Dplayer.models.url=http://127.0.0.1:3000"
.\gradlew.bat runClient
```

Keep the API terminal running while the game is open. The client requests `/users/<player-name>.cfg` automatically when a player is rendered.

To stop overriding the API URL in the current PowerShell window:

```powershell
Remove-Item Env:JAVA_TOOL_OPTIONS
```

## Endpoints

- `GET /health` — health check.
- `GET /users/<nickname>.cfg` — assigns `test_cape` and `santa_hat`.
- `GET /items/test_cape/model.cfg` and its PNG texture.
- `GET /items/santa_hat/model.cfg` and its PNG texture.

The cape is currently a static test model attached to the player's body. It verifies model loading, texture loading and rendering; it does not yet include vanilla-style cape movement.

This server is intended for local development only. It has no authentication and assigns both test cosmetics to every valid player name.
