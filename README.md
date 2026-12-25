# Yonto Media Server

Yonto Media Server is a small server that turns a folder of videos into a library for [Yonto Player](https://player.yonto.app).

You run it on the machine your videos are on, such as a NAS or an old PC.
It reads the names of your files and folders, sorts them into films and series, and shows them in Yonto Player with the posters, descriptions and subtitles you keep beside them.
It sends each file exactly as it is, and it never changes, moves or deletes anything in your folder.

**Do you need it?** Maybe not.
Yonto Player can open a folder on a NAS by itself, over SMB or WebDAV, with no server to run.
This is for people who would rather run a server, or who already keep their folders the way Emby reads them.

It is not affiliated with Emby.

- [What you need](#what-you-need)
- [Start it](#start-it)
- [Start it with Docker Compose](#start-it-with-docker-compose)
- [Start it on a Synology NAS](#start-it-on-a-synology-nas)
- [Add it in Yonto Player](#add-it-in-yonto-player)
- [How to arrange your folders](#how-to-arrange-your-folders)
- [The token](#the-token)
- [If it can't read your files](#if-it-cant-read-your-files)
- [Watching away from home](#watching-away-from-home)
- [Settings](#settings)
- [Updating](#updating)
- [What it doesn't do](#what-it-doesnt-do)
- [When something goes wrong](#when-something-goes-wrong)

## What you need

- A computer or NAS that is on when you want to watch, with **Docker**. Docker runs programs in a closed box of their own, called a container. On a NAS it is usually an app you install from the NAS's own app store.
- About 2 GB of free memory while Docker builds the server, which it does once and again at each update. After that the server itself needs little: 256 MB is plenty for most libraries.
- The internet for that build. Once it is built, the server never goes online by itself.

## Start it

Build it. This takes a few minutes, and longer on a small NAS:

```sh
docker build -t yonto-media-server https://github.com/yonto-app/yonto-media-server.git#main
```

If that says it can't find `git`, download this page's code instead (the green **Code** button, then **Download ZIP**), unzip it, open a terminal in the unzipped folder and run `docker build -t yonto-media-server .` with the dot at the end.

Then start it, changing the two parts in capitals:

```sh
docker run -d --name yonto-media --restart unless-stopped \
  -p 8080:8080 \
  -e TOKEN='YOUR OWN PASSWORD' \
  -v '/PATH/TO/YOUR/VIDEOS:/media:ro' \
  yonto-media-server
```

- **`YOUR OWN PASSWORD`** is a password you make up: at least 8 English letters and digits, with no spaces or signs. You type the same one in Yonto Player.
- **`/PATH/TO/YOUR/VIDEOS`** is the folder your videos are in. Keep the `:/media:ro` after it: `ro` means read-only, so the server can't change your files.
- If another program already uses port 8080, change the first `8080`, for example `-p 8090:8080`, and use 8090 in the app.

See how it is getting on:

```sh
docker logs yonto-media
```

When it has read your folder, it says how many videos it found.

## Start it with Docker Compose

Compose keeps the same settings in a file, so you don't have to remember a long command.
Save this as `compose.yaml` in a new folder and change the two parts in capitals:

```yaml
services:
  yonto-media:
    build: https://github.com/yonto-app/yonto-media-server.git#main
    image: yonto-media-server
    container_name: yonto-media
    restart: unless-stopped
    ports:
      - "8080:8080"
    environment:
      TOKEN: 'YOUR OWN PASSWORD'
    volumes:
      - '/PATH/TO/YOUR/VIDEOS:/media:ro'
```

Then, in that folder:

```sh
docker compose up -d
```

The first time, it builds the server before it starts it.

## Start it on a Synology NAS

These steps use **Container Manager**, which you install from Package Center on DSM 7.2 or later.
Names of buttons can differ a little between versions.

1. On this page, choose the green **Code** button, then **Download ZIP**.
2. In **File Station**, make a folder for it, such as `docker/yonto-media`, upload the ZIP there and extract it. You get a folder called `yonto-media-server-main`.
3. Find the path of your videos: in File Station, right-click the folder, choose **Properties** and copy **Location**. It looks like `/volume1/video`.
4. In **Container Manager**, choose **Project**, then **Create**. Give it a name, such as `yonto-media`, and for its path choose the `yonto-media-server-main` folder.
5. Choose to create the compose file there, and paste this, changing the part in capitals and, if yours is different, `/volume1/video`:

   ```yaml
   services:
     yonto-media:
       build: .
       image: yonto-media-server
       container_name: yonto-media
       restart: unless-stopped
       user: "1026:100"
       ports:
         - "8080:8080"
       environment:
         TOKEN: 'YOUR OWN PASSWORD'
       volumes:
         - '/volume1/video:/media:ro'
   ```

6. Go on to the end and let it build and start. A small NAS can take a quarter of an hour or more.
7. Open the project's **Log**. It says how many videos it found.

`user: "1026:100"` runs the server as the first account made on the NAS, which can usually read your shared folders.
If the log says it isn't allowed to read them, see [If it can't read your files](#if-it-cant-read-your-files).

If the NAS has too little memory for the build, build it on a computer with Docker instead and carry it over.
On the computer, use `linux/amd64` for a NAS with an Intel or AMD processor and `linux/arm64` for one with an ARM processor:

```sh
docker build --platform linux/amd64 -t yonto-media-server https://github.com/yonto-app/yonto-media-server.git#main
docker save -o yonto-media.tar yonto-media-server
```

In Container Manager, choose **Image** and import `yonto-media.tar`, then follow the steps above without the `build: .` line.

## Add it in Yonto Player

1. In Yonto Player, open **Settings**, then **Sources**, then **Add source**.
2. Choose **Yonto-compatible server**. In version 5.8.6 and earlier it is called **Custom HTTP**.
3. For **Base URL**, type the address of the machine the server is on and the port, such as `http://192.168.1.20:8080`. The machine's own settings, or your router's, show its address.
4. For **Auth token**, type the password you chose.
5. Choose **Test connection**, then **Save**.

Your library shows as **Films**, **Series** and **Other videos**.

## How to arrange your folders

If your folders already work in Emby, Jellyfin, Plex or Kodi, they will mostly work here as they are.
If you are starting fresh, this is all you need:

```
Films/
  Heat (1995)/
    Heat (1995).mkv
    Heat (1995).en.srt
    poster.jpg
Shows/
  The Wire (2002)/
    poster.jpg
    Season 1/
      The Wire - S01E01 - The Target.mkv
      The Wire - S01E02 - The Detail.mkv
    Specials/
      The Wire - S00E01 - Behind the Scenes.mkv
```

- **Films:** the title, then the year in brackets, on the folder or the file.
- **Two copies of a film**, such as `Heat (1995) - 1080p.mkv` and `Heat (1995) - 4K.mkv` in one folder, are one film, and you choose which to play.
- **Series:** a folder for the show, a folder for each season, and `S01E01` in each file's name. `1x01` is read too.
- **Posters:** `poster.jpg` or `folder.jpg` in the folder of the film or the show, and `fanart.jpg` or `backdrop.jpg` for the wide picture behind it.
- **Descriptions:** `.nfo` files, the small text files that Emby, Jellyfin, Kodi and tinyMediaManager can write.
- **Subtitles:** `.srt`, `.vtt`, `.ass` or `.ssa` files with the same name as the video, with the language after it: `Heat (1995).en.srt`. `forced`, `sdh` and `default` after the language are understood.
- **To hide a folder,** put an empty file called `.ignore` in it. A file called `.embyignore` hides only what it lists: one name or pattern on each line, such as `*-sample.mkv`.
- **Everything else** goes under Other videos, such as clips from a phone, trailers and extras.

The names at the top (`Films` and `Shows`) can be anything.
[How to name movie and TV show files](https://player.yonto.app/docs/name-movie-and-tv-files/) has many more examples.

After you add a file, refresh in the app to see it. Without that, the app can go on showing the list it has for a while.

## The token

The token is the server's password.
The server doesn't start without one, since anybody on your network could otherwise see and play everything in the folder.

If that is what you want, for example on a network only you use, leave out `TOKEN` and set `OPEN` to `true` instead: `-e OPEN=true`, or `OPEN: 'true'` in a compose file.
Then leave **Auth token** empty in the app.
Never do this on a server that can be reached from the internet.

The address of each video and picture works without the token, because players can't send one.
It can't be guessed, but anybody you give it to can play that one file until you change the token.

After changing the token, type the new one in the app.
A film in Continue playing may then say it isn't available: open the film's own page and play it from there, and it goes on from where you were.

## If it can't read your files

The server runs as a user with no special rights, so it can read only what everybody may read.
If the log says **This server isn't allowed to read**, run it as an account that can open your videos.

Accounts have numbers. In a terminal on the NAS or computer, `id` shows yours:

```sh
id
```

`uid=1000(sam) gid=100(users)` means `1000:100`.
Add that to the command, before `-p`, as `--user 1000:100`, or to the compose file as `user: "1000:100"`.
On a Synology NAS, the first account made is usually `1026:100`.

Don't run it as `root` or `0:0`. It never needs that.

## Watching away from home

Don't open the server's port to the internet: what it sends isn't encrypted, the token included.
Use a private network of your own instead, such as Tailscale or the VPN many NAS makers and routers offer.
With that on, your phone or TV reaches the server as if it were at home.

## Settings

| Setting | What it does | If you leave it out |
|---|---|---|
| `TOKEN` | The password the app must send. At least 8 English letters and digits, with no spaces. Signs work too, but a `$` in a compose file has to be written `$$`. | The server doesn't start, unless `OPEN` is on. |
| `OPEN` | `true` lets anybody in without a token. | Off |
| `PORT` | The port inside the container. You rarely need it: change the first number of `-p 8080:8080` instead. | `8080` |
| `HOST` | The address the server listens on. Leave it out in Docker. | Every address |
| `MEDIA_DIR` | The folder inside the container that your videos are in. | `/media` |

## Updating

Build it again, then replace the old one. Your films, and your place in them, are not kept in the server, so nothing is lost.

With Compose:

```sh
docker compose build --pull
docker compose up -d
```

Without it, run the `docker build` command from [Start it](#start-it) again, then `docker rm -f yonto-media`, then the same `docker run` command as before.

## What it doesn't do

- **It doesn't convert video.** Each file is sent as it is, so your device has to be able to play it, and your network has to be fast enough for it.
- **It doesn't look anything up online.** The posters and descriptions it sends are the ones beside your videos. Where a title has none, Yonto Player looks for them itself, unless you turn off **Look up posters and descriptions online** on the source's page.
- **It has no web page.** You browse and watch in Yonto Player.
- **It has no separate accounts.** One token lets you see everything in the folder.
- **It doesn't play a DVD copied as folders** (`VIDEO_TS`). An `.iso` file is listed, and a Blu-ray copied as folders (`BDMV`) is too when the film on it is one file.
- **It doesn't speak Emby's own language,** so Emby's apps can't connect to it.

## When something goes wrong

Look at the log first, with `docker logs yonto-media`, or under **Log** in Container Manager. It says in plain words what is wrong.

| What you see | What to do |
|---|---|
| The log says **Set TOKEN to a password of your own** | Give it a `TOKEN`. See [The token](#the-token). |
| The log says **TOKEN can hold only English letters, digits and signs, with no spaces** | Change `YOUR OWN PASSWORD` to a password of your own without spaces. |
| The log says **There is no folder at** | `MEDIA_DIR` names a folder that isn't in the container. Leave it out, and keep the `:/media:ro` after your own path. |
| The log says **Found 0 videos** | The path before `:/media` is probably not the folder your videos are in, or the `-v` line is missing. Docker makes an empty folder when a path is wrong, and doesn't tell you. |
| The log says **This server isn't allowed to read** | See [If it can't read your files](#if-it-cant-read-your-files). |
| The log says **Couldn't read**, and some folders | Everything else shows. For folders marked **not allowed**, see [If it can't read your files](#if-it-cant-read-your-files). |
| The log says **There are more videos here than fit in this container's memory** | Give the container more memory. |
| Docker says **port is already allocated** | Another program uses 8080. Change the first number, for example `8090:8080`. |
| The build stops with no clear reason | It has probably run out of memory. Close other programs, or build it on another computer. |
| The app can't connect | Check that the address starts with `http://` and ends with the port, that both are on the same network, and that a firewall on the server's machine lets the port through. Opening `http://ADDRESS:8080/health` in a browser should show `"status":"ok"`. |
| The app says the sign-in is wrong | The token in the app isn't the one the server has. |
| A film is missing | Refresh in the app. Then look under **Other videos**, and check the file's name. |
| A film won't play | Try it from the same device another way. The server sends the file as it is, so it is usually a format the device can't play. |

## For developers

It is written in Kotlin and speaks the open contract in [`contracts/content-source-http.md`](contracts/content-source-http.md), so any server that follows it can be a source in Yonto Player.
The JSON files beside it are the examples the tests hold the server to.
How names are read is in `naming/`, which is the code Yonto Player itself uses.

```sh
./gradlew test          # needs a JDK, and downloads JDK 25 for the build if you don't have it
docker build -t yonto-media-server .
```

This repository is exported from the one Yonto Player is developed in, so its files are replaced at each release.
Issues are welcome here.

## Licence

MIT, see [LICENSE](LICENSE).
