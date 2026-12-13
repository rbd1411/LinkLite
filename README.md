# LinkLite

**Share one URL, change where it leads, and decide how many times it can be opened.**

Imagine printing a QR code for an app launch. Before launch day it should open a waitlist. Afterwards it should take Android and iPhone users to their respective stores and everyone else to the web app. LinkLite handles all three routes behind one short URL.

**Java 21** · **Spring Boot** · **MongoDB** · **Redis** · **HTML, CSS and JavaScript**

[Run locally](#run-locally) · [Try two demos](#try-two-demos) · [API](#api) · [Tests](#tests)

![LinkLite dashboard with routing options and managed links](docs/smart-home.png)

## Run locally

Install Docker with Compose v2 or later. Make sure ports 8082, 27018 and 16379 are free.

```sh
git clone https://github.com/rbd1411/LinkLite.git
cd LinkLite
docker compose up --build
```

Open [LinkLite](http://127.0.0.1:8082/) once Spring Boot starts. It serves both the dashboard and the API. MongoDB stores links in a named volume. Run `docker compose down` to stop all three services and keep the data.

Scheduled times use the server's local clock. Compose defaults to `Asia/Kolkata`. If your browser uses a different time zone, set `TZ` in your shell to the matching IANA time zone before starting Compose.

## Try two demos

### Change a destination after sharing

1. Create an unlimited link to `http://127.0.0.1:8082/ui/mark.svg` and copy the short URL.
2. Open the short URL in a new tab. You should see the LinkLite logo.
3. In the dashboard, edit the destination to `http://127.0.0.1:8082/?demo=updated`.
4. Paste the **same short URL** into a new tab. It now opens the dashboard.

### Give one visitor access

1. Create a one-time link to the logo and paste its short URL into two tabs.
2. Both tabs show a confirmation page. A preview leaves the use available.
3. Click **Continue** in the first tab. The logo opens. Click **Continue** in the second tab and the server returns **410 Gone**.

The limit controls redirects through LinkLite. Anyone who already knows the final URL can still visit it directly.

<details>
<summary>View the confirmation screen</summary>

![One-time link confirmation](docs/one-time.png)

</details>

On Windows you can also run both scenarios automatically while the app is running. The [demo script](Rehearse-Demo.ps1) uses its own browser session and creates two links that expire in five minutes.

```powershell
powershell.exe -NoProfile -File .\Rehearse-Demo.ps1
```

## How it works

- **Routing** selects the pre-launch page first. After launch, the [controller](src/main/java/com/thenriquedb/url_shortener/controllers/ManagedLinkController.java) checks the browser's user agent for Android or iOS, then falls back to the default URL.
- **Editing** uses an HTTP-only owner cookie. MongoDB stores a hash of the token. The [dashboard](src/main/resources/static/ui/app.js) lists links for that browser. Clearing its cookies loses access to the editing controls. Edits preserve the original deadline and remaining uses.
- **One-time access** separates preview from confirmation. The [managed link service](src/main/java/com/thenriquedb/url_shortener/services/ManagedLinkService.java) checks the expiry and a positive remaining count in the same MongoDB `findAndModify` operation that decrements the counter. Only one request can claim the last use.
- **Storage** keeps [managed links](src/main/java/com/thenriquedb/url_shortener/shared/schemas/ManagedLink.java) in MongoDB. The [basic shortener](src/main/java/com/thenriquedb/url_shortener/services/UrlService.java) uses Redis to cache simple redirects. Managed links always read current routing and usage data from MongoDB.

## API

Send a JSON body to `POST /api/links` to create a device-aware link with one use.

```json
{
  "routes": {
    "url": "https://example.com/home",
    "androidUrl": "https://example.com/android",
    "iosUrl": "https://example.com/ios"
  },
  "maxUses": 1
}
```

Omit `maxUses` for unlimited redirects or set it to 1–10,000. To schedule a launch, supply both `launchAt` and `beforeLaunchUrl` inside `routes`. The optional `expiresAt` field belongs at the top level. Use local date-times such as `2030-04-01T09:00:00`.

| Request | Result |
|---|---|
| `GET /api/links` | List this browser's managed links |
| `POST /api/links` | Create a link and return its ID with HTTP 201 |
| `PUT /api/links/{id}` | Replace the routes using the inner routes object as the body |
| `GET /{id}` | Redirect an unlimited link with 302 or preview a capped link with 200 |
| `POST /open/{id}` | Submit form data `confirm=yes` to claim a use and redirect with 303 |
| `POST /shorten` | Create a simple short URL from `{"url":"https://example.com"}` |

Save the owner cookie between API requests if you want to list or edit the links. Visiting a missing or expired link returns 404. An exhausted link returns 410 while its record exists.

## Tests

With JDK 21 installed, start the database services and run the Maven wrapper. On Windows replace the last command with `.\mvnw.cmd test`.

```sh
docker compose up -d --wait mongo redis
./mvnw test
```

The [integration tests](src/test/java/com/thenriquedb/url_shortener/ManagedLinkTests.java) exercise routing, edit permissions, input validation and concurrent claims against real services. One test sends eight simultaneous requests for the last use and verifies that exactly one succeeds.
