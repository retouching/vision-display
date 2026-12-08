# Security

Vision Display runs in the JVM of a game server, with its file system and its network. It downloads and decodes
content chosen by others. These rules keep that content from reaching the server's network, its memory or its files.
A request that reaches a private address reads the internal network of the host and the metadata service of its
cloud; a file that lies about its size takes the memory of the server and of every player on it.

A rule of this page is cited by its identifier, `S1` to `S19`. The rules of load are in
[performance.md](performance.md) (`P1` and the following).

## What is untrusted

| Input | Chosen by | Risk |
|---|---|---|
| a URL | an administrator, a plugin | a request to the internal network, a token shown in a log |
| a DNS answer | whoever holds the zone of the host | a public name that resolves to an internal address |
| the response of a URL | the remote server | a body without end, a decompression bomb, a redirect to the inside, an answer that never finishes |
| an image, a GIF | whoever made the file | memory exhaustion at decoding, a decoder that throws |
| a `.vf` file | whoever encoded it | a size that lies, an offset outside the file, an index outside the palette |
| a command argument | whoever holds the permission, the console, a command block | a path outside the media folder, an identifier that breaks `screens.yml`, colour codes in a message, a number out of range |
| a template variable (`{name}`) | a player | an injection in the URL |
| a video given to the command line | whoever made the file | FFmpeg opening a network address or another file named inside the video |

A plugin that calls the API is trusted like the server itself: it already runs in the same JVM. Only S8 is lifted
for it. Every other rule and every limit of "Limits" holds for an API caller. What the code of another plugin may do
on the threads of Vision Display is in [api.md](api.md).

## The rules

**S1. Only `http` and `https` are fetched.** Every other scheme is refused when the source is created, and again at
each hop of a redirect (S3). A URL with user information (`user:pass@`) is refused the same way: it carries a
credential, and it hides the real host from a reader. The text of a URL is parsed in one place (S11).

**S2. A non-public address is refused before every request.** The check runs immediately before each request: the
first one, each refresh and each hop of a redirect, never once when the source is created. One call to the resolver
gives the addresses of the host. Every address is checked, and one refused address refuses the host. A host without
an address is refused.

- An IPv4 address is public when it is in none of these ranges: `0.0.0.0/8`, `10.0.0.0/8`, `100.64.0.0/10`,
  `127.0.0.0/8`, `168.63.129.16/32`, `169.254.0.0/16`, `172.16.0.0/12`, `192.0.0.0/24`, `192.0.2.0/24`,
  `192.88.99.0/24`, `192.168.0.0/16`, `198.18.0.0/15`, `198.51.100.0/24`, `203.0.113.0/24`, `224.0.0.0/4`,
  `240.0.0.0/4`.
- An IPv6 address is public when it is inside `2000::/3` and in none of `2001::/23`, `2001:db8::/32`, `2002::/16`.
  Everything outside `2000::/3` is refused without a list: loopback, unspecified, IPv4-compatible, NAT64
  (`64:ff9b::/96`), unique local, link-local, site-local, multicast.
- The check reads the bytes of the address (`InetAddress.getAddress()`), never the text of the host, and never the
  `isSiteLocalAddress` family of methods, which knows neither carrier-grade NAT nor unique local IPv6.
- Java turns an IPv4-mapped IPv6 address into an IPv4 address when it parses it: the 4-byte branch checks it, and
  no code of the project converts it.
- The port is not filtered.

`169.254.0.0/16` holds the metadata address of the clouds; `168.63.129.16` is a platform address of Azure. The one
exception to this rule is the list of internal hosts of S16. Model: "Checking an address".

**S3. Redirects are followed by hand.** The client is built with `HttpClient.Redirect.NEVER`. A `301`, `302`, `303`,
`307` or `308` gives a `Location`, resolved against the URL of the hop; the new URL goes through S1, S2 and S16 again
before its request leaves. A redirect from `https` to `http` is refused. `url.max-redirects` caps the number of hops,
and the deadline of S4 covers all of them. Without this rule, a public host that answers with a redirect to
`http://169.254.169.254/` passes the filter of the first URL.

**S4. A download is bounded in bytes and in time.** One `HttpClient` serves every download. It is built once, at
enable, as the model "Downloading" shows.

- Bytes: the body is counted as it arrives, and the exchange is cancelled at the first byte past `url.max-download`.
  `Content-Length` never sizes an allocation; a `Content-Length` over the limit refuses the answer before its body is
  read.
- Time: one deadline, `url.timeout`, covers the whole download, that is every hop, the headers and the body.
  `HttpRequest.Builder.timeout` stops at the headers on Java 21 to 25, so it is never the only bound: the downloader
  waits on the future of `sendAsync` with the time left, then calls `cancel(true)`. A connect timeout bounds the
  connection.
- Proxy: the client is built with `HttpClient.Builder.NO_PROXY`. A proxy of the system would resolve the host itself
  and undo S2.
- Content coding: the request sends `Accept-Encoding: identity`, and an answer whose `Content-Encoding` is not
  `identity` is refused. `media` never opens a `GZIPInputStream` nor an `InflaterInputStream` on a body: a few
  kilobytes of compressed zeros inflate into gigabytes.
- Status: `200` gives a body, `304` answers a conditional request, `301`, `302`, `303`, `307` and `308` go to S3.
  Every other status is a failure.
- Concurrency: the number of simultaneous downloads is limited in total and per host. A download that cannot start
  before its deadline fails. One download runs per resolved source, as P9 ([performance.md](performance.md)) asks:
  a refresh asked while one runs joins it. A source is never refreshed more often than `url.min-refresh`.
- Stopping: the client is stopped at disable by `shutdownNow()` and a bounded wait, never by `close()` nor a
  try-with-resources, which wait without a bound ("Stopping an executor" of [java.md](java.md)).

Never, in `media`: `BodyHandlers.ofByteArray()`, `BodyHandlers.ofString()` or `BodyHandlers.ofInputStream()` on a
remote body, `HttpClient.newHttpClient()`, `Redirect.NORMAL` or `Redirect.ALWAYS`.

**S5. The type is read from the bytes.** The first bytes of the content decide whether it is a PNG, a JPEG, a GIF or
a WebP; every other type is refused. The `Content-Type` header and the extension are ignored. The bytes are then
decoded by the one `ImageReader` of that type, which `media` picks itself.

- For PNG, JPEG and GIF the reader comes from `ImageIO.getImageReadersByFormatName`. For WebP, `media` holds the
  `ImageReaderSpi` of TwelveMonkeys ImageIO and creates the reader with `createReaderInstance()`, without
  registering anything in the JVM.
- Never `ImageIO.read` nor `ImageIO.getImageReaders`: any reader that another plugin registered in the JVM can claim
  the bytes, for a type this rule refuses too.
- Never `ImageIO.scanForPlugins`, never a registration in `IIORegistry`: the registry belongs to the JVM and
  outlives the plugin.

**S6. Dimensions are checked before any pixel is decoded.** A small file must not expand into gigabytes.

- The reader takes its input from memory: a `MemoryCacheImageInputStream` over the bytes, given with
  `setInput(input, true, true)`. Never `ImageIO.createImageInputStream`, which may write a cache file in the
  temporary folder, and never `ImageIO.setUseCache`, a static of the JVM that every plugin shares.
- The width and the height are read with `getWidth` and `getHeight` and compared to `limits.max-image-pixels` before
  `read`, for each image of the file.
- A GIF does not state its frame count. Its frames are read one by one, and the file is refused at frame
  `limits.max-gif-frames + 1` or when the budget of S17 is passed.
- The reader is released with `dispose()` in a `finally`.
- The call to the decoder is one of the places where `RuntimeException` is caught: the failure is wrapped in a
  `SourceLoadException` with its cause, never lost ([java.md](java.md), "Where an exception ends").

Model: "Decoding an image".

**S7. A player never chooses where the server connects.** A URL template is written by an administrator or a plugin.
The only values taken from a player are the template variables, `{uuid}` and `{name}`.

- A variable is allowed in the path and in the query only. A template with a variable in the scheme, the user
  information, the host or the port is refused when it is created.
- A value is encoded so that only `A-Z a-z 0-9 - _` stay as they are. Every other byte of its UTF-8 form becomes
  `%XX`, the dot included: a value of `..` must not climb a path. Never `URLEncoder`, which encodes a form field and
  keeps the dot.
- After expansion the URL is parsed again, and its scheme, host and port are compared to those of the template. A
  difference refuses the URL.

**S8. Commands read files inside `media/` only.** A path given to a command is checked in two steps, off the server
thread, on the virtual thread that loads the source.

1. As text: the path is relative, holds no `..` segment and is valid for the file system.
2. On disk: its real path is inside the real path of `media/`, and it is a regular file.

The file is opened by its real path. `media/` itself may be a symbolic link; a link inside it that leaves it is
refused. An image or a GIF, read whole, is no larger than the limit of a local file; a `.vf` file is read as a stream
and bounded by S9. A path read back from `screens.yml` goes through the same check. The message to the sender never
holds the absolute path. The API accepts any `Path`: its caller is trusted. Model: "Confining a command path".

**S9. A parser checks every value it reads.** The `.vf` reader checks the magic, the version, every size against the
limits of the format, every offset against the length of the file, and every pixel against the palette. Sizes are
combined with exact arithmetic (`Math.multiplyExact`, `Math.toIntExact`). The format is the one of the design
until `docs/vf/` is written at lot 9.

- A count is checked against the bytes that remain before it sizes anything: an index of `blocks × 16` bytes fits
  between its position and the end of the file, and a frame with `n` bits set has `n × 256` bytes left in its block.
- A declared size is a claim. The declared decompressed size is checked against the 64 MiB of the format, and
  decompression stops with `InvalidVfException` at the first byte past the declared size.
- The window size is read from the header of the zstd frame and checked against the 8 MiB of the format before the
  decompressor allocates.
- Every read checks its bounds against the current size of the file. A file replaced or cut during playback gives
  `InvalidVfException`, never `EOFException` nor `BufferUnderflowException`.
- A file that fails a check is refused with `InvalidVfException`. When the failure comes after playback started,
  playback stops, the screen keeps its last frame, `ScreenSourceErrorEvent` fires once and a `WARNING` names the
  file and the offset.

Model: "Checking a size before allocating".

**S10. Only `cli` starts a process.** Encoding a video runs outside the game server, so the plugin never needs one.
The command line starts FFmpeg with `ProcessBuilder` and a list of arguments: no shell, and no file name
concatenated into a command line.

- The binary is an absolute path: the value of `--ffmpeg`, or the first `ffmpeg` found by the command line's own
  search of the entries of `PATH`. Never the bare name, so that the binary that runs is the one this search found.
- The input is a local file, written as `file:` and its absolute path immediately after `-i`.
- FFmpeg receives an allow-list of protocols and an allow-list of formats as arguments, before the input. The
  protocols are `file` alone; the content of the list of formats is decided at the sketch of lot 10.
- `-nostdin` is always passed, and the standard input of the process is closed at once.
- The error stream is drained on its own virtual thread into a bounded buffer that keeps the end of the stream, and
  is shown on failure. An error stream left unread blocks FFmpeg.
- A frame is exactly `width × height × 3` bytes. A shorter read is the end of the video or a failure. Every read of
  the output waits with a timeout, as P8 ([performance.md](performance.md)) asks.
- The output is written to `<name>.vf.part` and moved with `ATOMIC_MOVE` once the exit code is 0. On failure the
  process is destroyed, by `destroyForcibly` after a delay, and the `.part` file is deleted. A shutdown hook does
  the same when the command line is interrupted.

Model: "Starting FFmpeg".

**S11. The query string of a URL is never shown.** A query string may hold a token. Logs, messages and `/vd info`
show the scheme, the host, the port and the path only; a template keeps its variables as `{name}`.

- Every type that carries a URL overrides `toString()` to print that redacted form: the records of `api`
  (`UrlTemplate`, `UrlSource`) and the internal types alike. The `toString()` a record generates prints the whole
  URL.
- The whole URL leaves its type through one accessor, used by the downloader and by the writer of `screens.yml`.
- The text of a URL is parsed in one place. A failure is reported there in the words of the project
  (`url refused: not a valid URL`) and the exception of the JDK is not kept as the cause, because its message holds
  the input. This is the one place where a cause is dropped, and a comment says why.
- A message of the project never holds the `getMessage()` of an exception the project did not throw.

**S12. Every command checks its permission.** One permission per subcommand, granted to operators by default. Tab
completion lists nothing to a sender without the permission. The grammar of the arguments, the identifiers and the
messages are in [platforms.md](platforms.md) ("Commands and messages").

**S13. No code is downloaded or loaded at run time.** No library downloader, no `libraries:` entry in `plugin.yml`,
no class loaded from a file or a URL. Every dependency is in the version catalog, shaded and relocated in the jar.

**S14. A new dependency is the owner's call.** It needs a licence compatible with Apache 2.0, a release in the last
twelve months, and a need that the JDK does not cover. It also runs unchanged on every JVM of the range, from Java 21
to the JVM of the newest supported server, without a JVM flag, without `sun.misc.Unsafe`, without native code and
without a multi-release jar that changes its behaviour between them. The task that adds it runs its tests on Java 21
and on the newest JVM of the range. The zstd library is pure Java and is held to the same test at lot 1; when no
library passes, the question goes back to the owner. The list of the agreed dependencies and the supply chain
(lockfiles, verification of checksums, workflows) are in [build.md](build.md).

**S15. Every limit is a setting with a default and a ceiling.** The form of a limit and the table of the known ones
are in "Limits". A bound that the administrator may raise is a limit, never a private constant. No code removes a
limit, and no value of a setting turns one off.

**S16. A host list is exact and is checked at every hop.** Two lists exist, under two keys.

- `url.allowed-hosts` is the allow-list of public hosts. When it is not empty, a request goes only to a host equal
  to one of its entries. The comparison is exact: in lower case, after the IDN conversion (`IDN.toASCII`), without
  the port and without a trailing dot. No pattern, no wildcard and no suffix match exists: `evil-example.com` and
  `example.com.evil.net` never match `example.com`. The list is checked at every hop of a redirect, before the DNS
  resolution. It never replaces S2: an allowed host that resolves to a private address is refused.
- The list of internal hosts names the hosts an administrator opens on purpose. It exists from the first release,
  under a key of its own, empty by default, whose name is fixed at the sketch of lot 8. An entry lifts S2 for that
  host alone, at every hop, with the same exact comparison. It lifts nothing else: S1, S3, S4 and every check of the
  content still hold, and a redirect from a listed host to another host goes through S2. Whether a listed internal
  host must also appear in a non-empty `url.allowed-hosts` is settled at the sketch of lot 8. The risk is written
  for the administrator in `docs/usage/configuration.md`, at lot 8.

**S17. Decoded content has a budget in bytes.** A count of frames does not bound memory: with the defaults of the
design, 600 frames on a screen of 16 × 9 maps are 1.4 GB of indexed pixels before any delta.

- One animation: the bytes of its stored form, the deltas of P17 ([performance.md](performance.md)), are bounded.
  The first bound is computed with `Math.multiplyExact` from the frame count and the size of the screen before the
  first conversion, and the counter is checked again at each frame, because a GIF does not state its frame count.
- All content: the animations of every content group share one budget. A source that would pass it is refused
  with `SourceRefusedException`, and the screen keeps what it showed. The canvases have a bound of their own
  ("Limits"); the sketch of lot 9 decides whether the two become one budget.
- Content over a budget is refused, never truncated in silence.
- `OutOfMemoryError` is never caught ([java.md](java.md), "Where an exception ends"). These budgets exist so that it
  does not happen.

**S18. No switch turns a check off.** The production code has no way to skip the address filter or any check of this
page: no setting, no system property, no environment variable, no setter, no test mode. A test replaces the
resolver and the address check through the constructor of the downloader ([tests.md](tests.md), "Seams for hostile
inputs"). The list of internal hosts of S16 is the only way to reach a non-public address.

**S19. A value from outside loses its control characters before it enters a log line.** A file name, a host, a
player name or a header value with a line break otherwise forges a line of the server log. Colour codes in a message
to a player are in [platforms.md](platforms.md) ("Commands and messages").

## Limits

A limit is a bound that the administrator sets in `config.yml`. A constant is an internal value that nobody tunes
from a file; the constants of the load are in "The budgets" of [performance.md](performance.md).

- A limit has four parts: a key of `config.yml`, a default, a ceiling in the code, and what happens when it is
  reached.
- A limit is read as a positive number with its unit. `0`, a negative number, an empty value or a word such as
  `unlimited` is an invalid setting, never "no limit". What an invalid setting does at startup is in
  [platforms.md](platforms.md) ("The settings").
- The ceiling is a constant of the code that no setting passes. A value above it is an invalid setting.
- The default lives in the record of the settings, which the plugin loads at enable and at `/vd reload`, as L15
  ([AGENTS.md](../../AGENTS.md)) asks.
- A limit holds for every caller, the API included.
- Reaching a limit refuses, with the exception the table names. Nothing is truncated or dropped in silence.
- Every bound of the project has a line in this table or in "The budgets". A task that needs a bound without a line
  asks the owner.

This page gives no value beyond the defaults that the design already fixes. Each value, each ceiling and the
name of each key marked "at the sketch" is decided at the sketch of the lot that delivers the limit. The `engine`
section of `config.yml` arrives at lot 5, the `url` and `limits` sections at lot 8. A limit that a lot delivers before
its section applies with its default, as a constant of the class that owns it, until lot 8 reads it from
`config.yml`.

| Limit | Key | Default of the design | Lot | When reached |
|---|---|---|---|---|
| size of a screen, in maps | `limits.max-screen-size` | `16x9` | 5 | the screen is refused |
| number of screens | `limits.max-screens` | `64` | 5 | the screen is refused |
| pixels of a source image | `limits.max-image-pixels` | `16000000` | 4 | `SourceRefusedException` |
| size of a local image or GIF file | at the sketch | at the sketch | 4 | `SourceRefusedException` |
| frames of a GIF | `limits.max-gif-frames` | `600` | 9 | `SourceRefusedException` |
| memory of one decoded animation (S17) | at the sketch | at the sketch | 9 | `SourceRefusedException` |
| memory of all decoded content (S17) | at the sketch | at the sketch | 9 | `SourceRefusedException`; the screen keeps what it showed |
| size of a download | `url.max-download` | `8MB` | 8 | `SourceRefusedException`; the exchange is cancelled |
| connect timeout | at the sketch | at the sketch | 8 | `SourceLoadException` |
| time of a whole download | `url.timeout` | `10s` | 8 | `SourceLoadException`; the exchange is cancelled |
| hops of a redirect | `url.max-redirects` | `3` | 8 | `SourceRefusedException` |
| simultaneous downloads, in total | at the sketch | at the sketch | 8 | the download waits, and fails at its deadline with `SourceLoadException` |
| simultaneous downloads, per host | at the sketch | at the sketch | 8 | the same |
| refresh interval of a URL | `url.min-refresh` | `5s` | 8 | no source is refreshed more often; what a source created with a shorter interval does is decided at the sketch of lot 8 |
| bandwidth of one viewer | `engine.bandwidth-per-viewer` | `2MB` | 3 | the tiles stay dirty and leave with a later frame |
| bandwidth of all viewers | at the sketch | at the sketch | 3 and 11 | the tiles stay dirty and leave with a later frame |
| memory of the canvases | at the sketch | at the sketch | 3 and 11 | the screen or the source is refused |
| threads of the media pool | `engine.media-threads` | at the sketch | 4 | the loads wait in the queue of the pool, and a full queue fails the load with `SourceLoadException`, P18 ([performance.md](performance.md)) |

Three bounds belong to the `.vf` format and are not settings. A file that passes one is refused with
`InvalidVfException`, and changing one changes the format, under L14 ([AGENTS.md](../../AGENTS.md)).

| Bound of the format | Value |
|---|---|
| maps of a video, `columns × rows` | 256 |
| decompressed size of a block | 64 MiB |
| window of a zstd frame | 8 MiB |

## Models

The examples follow the "Blank lines" rule of [java.md](java.md).

### Checking a size before allocating

Write:

```java
int pixelCount(int width, int height, int maxPixels) {
    if (width <= 0 || height <= 0) {
        throw new InvalidVfException("vf header refused: dimensions " + width + "x" + height);
    }

    long pixels = Math.multiplyExact((long) width, (long) height);

    if (pixels > maxPixels) {
        throw new InvalidVfException("vf header refused: " + pixels + " pixels, limit " + maxPixels);
    }

    return Math.toIntExact(pixels);
}
```

Never:

```java
byte[] frame = new byte[width * height];
```

### Checking an address

Write:

```java
private static final List<AddressRange> REFUSED_V4 = AddressRange.all(
        "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "168.63.129.16/32", "169.254.0.0/16",
        "172.16.0.0/12", "192.0.0.0/24", "192.0.2.0/24", "192.88.99.0/24", "192.168.0.0/16", "198.18.0.0/15",
        "198.51.100.0/24", "203.0.113.0/24", "224.0.0.0/4", "240.0.0.0/4");
private static final AddressRange GLOBAL_V6 = AddressRange.of("2000::/3");
private static final List<AddressRange> REFUSED_V6 = AddressRange.all("2001::/23", "2001:db8::/32", "2002::/16");

boolean isPublic(InetAddress address) {
    byte[] bytes = address.getAddress();

    return switch (bytes.length) {
        case 4 -> noneContains(REFUSED_V4, bytes);
        case 16 -> GLOBAL_V6.contains(bytes) && noneContains(REFUSED_V6, bytes);
        default -> false;
    };
}
```

Never:

```java
boolean isPublic(InetAddress address) {
    return !(address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress());
}
```

`UrlFilterTest` holds one parameterised case per range: its first address, its last address and the two neighbours
outside it.

### Downloading

The client, built once at enable:

```java
HttpClient client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NEVER)
        .proxy(HttpClient.Builder.NO_PROXY)
        .connectTimeout(limits.connectTimeout())
        .executor(ioExecutor)
        .build();
```

`ioExecutor` is the one named executor of the virtual threads, and the download runs on one of them. `filter.check`
applies S1, S16 and S2 and throws `SourceRefusedException`.
The model leaves out the conditional request and its `304`.

```java
byte[] fetch(URI start) throws InterruptedException {
    long deadline = ticker.nanos() + limits.timeout().toNanos();
    URI target = start;

    for (int hop = 0; hop <= limits.maxRedirects(); hop++) {
        filter.check(target);
        HttpResponse<byte[]> response = exchange(target, deadline);
        refuseContentCoding(response);

        if (response.statusCode() == 200) {
            return response.body();
        }

        target = redirectTarget(target, response);
    }

    throw new SourceRefusedException("url refused: more than " + limits.maxRedirects() + " redirects");
}

private HttpResponse<byte[]> exchange(URI target, long deadline) throws InterruptedException {
    HttpRequest request = HttpRequest.newBuilder(target).header("Accept-Encoding", "identity").GET().build();
    CompletableFuture<HttpResponse<byte[]>> pending =
            client.sendAsync(request, info -> new BoundedBody(info, limits.maxDownloadBytes()));

    try {
        return pending.get(deadline - ticker.nanos(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException late) {
        pending.cancel(true);
        throw new SourceLoadException("url unreachable: no complete answer within " + limits.timeout(), late);
    } catch (InterruptedException stopped) {
        pending.cancel(true);
        throw stopped;
    } catch (ExecutionException failed) {
        throw failureOf(failed.getCause());
    }
}

private URI redirectTarget(URI from, HttpResponse<byte[]> response) {
    if (!REDIRECT_STATUSES.contains(response.statusCode())) {
        throw new SourceLoadException("url unreachable: status " + response.statusCode());
    }

    URI next = from.resolve(location(response));

    if (from.getScheme().equalsIgnoreCase("https") && !next.getScheme().equalsIgnoreCase("https")) {
        throw new SourceRefusedException("url refused: a redirect leaves https");
    }

    return next;
}
```

- `BoundedBody` is an `HttpResponse.BodySubscriber<byte[]>`. It refuses a `Content-Length` over the limit, adds
  `ByteBuffer.remaining()` in `onNext`, and past the limit calls `subscription.cancel()` and fails with
  `SourceRefusedException`.
- `refuseContentCoding` throws `SourceRefusedException` when the answer has a `Content-Encoding` other than
  `identity`.
- `location` reads the `Location` header as a `URI` and throws `SourceRefusedException` when it is missing or
  invalid.
- `failureOf` returns the cause when the project threw it, and a `SourceLoadException` that wraps it otherwise.

### Decoding an image

```java
BufferedImage decode(byte[] bytes, ImageType type) {
    ImageReader reader = readers.create(type);

    try (ImageInputStream input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
        reader.setInput(input, true, true);
        refuseOversized(reader.getWidth(0), reader.getHeight(0));

        return reader.read(0);
    } catch (VisionDisplayException refusal) {
        throw refusal;
    } catch (IOException | RuntimeException broken) {
        throw new SourceLoadException("image unreadable: decoding failed", broken);
    } finally {
        reader.dispose();
    }
}

private void refuseOversized(int width, int height) {
    if (width <= 0 || height <= 0 || Math.multiplyExact((long) width, (long) height) > limits.maxImagePixels()) {
        throw new SourceRefusedException("image refused: " + width + "x" + height + " is over the limit");
    }
}
```

Never:

```java
BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
```

### Confining a command path

`confine` touches the disk: it runs on the virtual thread that loads the source, never in the command handler.

```java
Path confine(Path mediaRoot, String argument) {
    Path relative = relativePath(argument);

    try {
        Path root = mediaRoot.toRealPath();
        Path real = root.resolve(relative).toRealPath();

        if (!real.startsWith(root) || !Files.isRegularFile(real)) {
            throw new SourceRefusedException("media file refused: not a file of the media folder");
        }

        return real;
    } catch (IOException missing) {
        throw new SourceRefusedException("media file refused: no such file", missing);
    }
}

private static Path relativePath(String argument) {
    Path path;

    try {
        path = Path.of(argument);
    } catch (InvalidPathException invalid) {
        throw new SourceRefusedException("media file refused: not a valid file name", invalid);
    }

    if (path.isAbsolute() || path.getRoot() != null || containsParent(path)) {
        throw new SourceRefusedException("media file refused: outside the media folder");
    }

    return path;
}
```

Never:

```java
Path resolved = mediaRoot.resolve(argument).normalize().toRealPath();
```

The text is checked first because `toRealPath` already reads the disk: a path that holds a root or a `..` segment is
refused before any file is touched, and a null character gives `InvalidPathException` instead of a stack trace.

### Starting FFmpeg

```java
List<String> command = List.of(
        ffmpeg.toString(), "-nostdin", "-hide_banner", "-loglevel", "error",
        "-protocol_whitelist", "file", "-i", "file:" + video.toAbsolutePath(),
        "-vf", scaleFilter, "-r", fps, "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1");
```

The allow-list of formats joins this list at lot 10, before `-i`.

Never:

```java
new ProcessBuilder("sh", "-c", "ffmpeg -i " + video + " -f rawvideo -").start();
```

## Known weaknesses

DNS rebinding is not closed. The address checked in S2 and the address the HTTP client connects to come from two
resolutions, and a hostile DNS server can answer differently between them. `java.net.http.HttpClient` has no entry
point for a resolver and refuses a `Host` header set by the caller, so the connection cannot be pinned to the checked
address. Two things narrow the window: the check runs immediately before each request, and the JVM caches a DNS
answer. An administrator who sets `networkaddress.cache.ttl=0` opens it again. The protection that does not depend
on DNS is the allow-list of hosts (S16), which `docs/usage/configuration.md` will recommend at lot 8. Never work
around this by connecting to the address with the certificate checks relaxed.

## Deviations

A deviation from this page or from [performance.md](performance.md) exists only once the owner agreed to it. It is
then written here with its rationale, its cost if it is wrong, and the date of the agreement. An agent that cannot
meet a rule stops and asks; it never writes a deviation on its own. The task reviewer accepts only the deviations
written in this section, and reports one that a diff adds as Critical unless the brief quotes the agreement. The
branch reviewer applies the same rule to the whole change, the agreement being quoted by the spec.

None so far.

## Subjects held by other pages

| Subject | Page |
|---|---|
| validation of the settings, what an invalid `config.yml` does at startup | [platforms.md](platforms.md), "The settings" |
| the persisted screens, an unreadable `screens.yml` | [platforms.md](platforms.md), "The persisted screens" |
| arguments of the commands, identifiers, messages, colour codes | [platforms.md](platforms.md), "Commands and messages" |
| enable, disable, stopping threads and executors | [platforms.md](platforms.md), "The life of the plugin"; [java.md](java.md), "Stopping an executor" |
| code of other plugins on the threads of Vision Display, events | [api.md](api.md) |
| where an exception ends, `Error`, the handler of an uncaught exception | [java.md](java.md), "Where an exception ends" |
| bounded read of a file, queues, budgets, constants of the load | [performance.md](performance.md) |
| supply chain: lockfiles, checksums, workflows, release | [build.md](build.md) |
| tests of hostile inputs, their seams, failure paths | [tests.md](tests.md) |

## What holds these rules

| Rule | Held by |
|---|---|
| S1, S2, S16 | `UrlFilterTest`: one case per range of S2, the schemes, the user information, the two host lists |
| S3 | unit tests of the downloader against the loopback HTTP server of the JDK: a redirect to a refused address, from `https` to `http`, past `url.max-redirects`, from an allowed host to another host |
| S4 | the architecture test of `media`, which refuses `BodyHandlers.ofByteArray`, `ofString`, `ofInputStream` and `HttpClient.newHttpClient()`; unit tests with a body past the limit, a body that never ends and a content-coded answer |
| S5, S6 | the architecture test of `media`, which refuses `ImageIO.read`, `ImageIO.getImageReaders`, `ImageIO.createImageInputStream`, `ImageIO.setUseCache`, `ImageIO.scanForPlugins` and a registration in `IIORegistry`; unit tests with a header that declares more pixels than the limit and a GIF past its frame limit |
| S7 | unit tests of `UrlTemplate`: a variable in the host is refused, a value of dots is encoded, a parameterised test over a list of seeds compares scheme, host and port after expansion |
| S8 | unit tests of the confinement in a temporary folder: `..`, an absolute path, a link that leaves `media/`, a folder; review for the thread |
| S9 | unit tests of the `.vf` reader on the hostile reference files; review |
| S10 | the architecture tests, which refuse `ProcessBuilder`, `Process` and `Runtime.exec` outside `cli`; unit tests of the argument list; review |
| S11 | `neverPrintsTheQueryStringOfAUrl`, run on every type that carries a URL; review for the messages |
| S12 | unit tests of each command with a sender without the permission |
| S13 | the unit test that reads `plugin.yml`; the check of the plugin jar ([build.md](build.md)) |
| S14 | the owner; the lockfiles and the dependency verification ([build.md](build.md)); review |
| S15, "Limits" | unit tests of the settings ([platforms.md](platforms.md)); review: a bound without a line in the table, a value that turns a limit off |
| S17 | unit tests: an animation over its budget is refused, a source over the common budget leaves the screen as it was |
| S18 | review alone; a switch found in a diff is Critical |
| S19 | unit test of the method that cleans a value for a log line; review for its callers |
| "Deviations" | the task reviewer and the branch reviewer |

## To confirm

Facts about the outside that no agent verified yet. Each is settled by the lot named, and none is written as a rule
until then.

- `java.net.http.HttpClient` never decompresses a body on its own (lot 8).
- The JVM caches a successful DNS answer for 30 seconds by default, `networkaddress.cache.ttl` (lot 8).
- The ranges of S2 against the IANA special-purpose registries for IPv4 and IPv6 as they stand at lot 8, the ranges
  added since this list was written included, for example `3fff::/20` (lot 8).
- The role of `168.63.129.16` and its reach from an Azure virtual machine (lot 8).
- What `URISyntaxException.getMessage()` holds of its input (lot 8).
- The class name of the WebP `ImageReaderSpi` of TwelveMonkeys ImageIO, and what it does with an animated WebP
  (lot 4).
- ImageIO does not find a reader shaded in the plugin jar without a registration, and `IIORegistry` keeps a
  registered reader after the plugin is disabled (lot 4; in-game check: a WebP shows on a server).
- The first reader that `ImageIO.getImageReadersByFormatName` returns for PNG, JPEG and GIF is the one of the JDK,
  even when another plugin registered a reader of the same format (lot 4).
- The unchecked exceptions that the readers of the JDK throw on a corrupt file, among them
  `IndexOutOfBoundsException`, `IllegalArgumentException` and `NegativeArraySizeException` (lot 4).
- The pure Java zstd library: it runs from Java 21 to the newest JVM of the range without `sun.misc.Unsafe` and
  without a flag, it reads frames as a stream, and it lets the reader check the window size before it allocates
  (lot 1).
- On Windows, `toRealPath` on a UNC path (`\\host\share`) opens an SMB connection before the check refuses it
  (lot 5).
- On Windows, how `ProcessBuilder` resolves a bare program name, the current folder included (lot 10).
- FFmpeg: the name and the syntax of the option that limits the formats (`-format_whitelist`), whether
  `-protocol_whitelist file` before `-i` leaves the output `pipe:1` usable, and how a file name that starts with `-`
  is read after `-i` (lot 10).
