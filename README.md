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
- [Several libraries](#several-libraries)
- [Use the libraries you have in Emby](#use-the-libraries-you-have-in-emby)
- [The token](#the-token)
- [If it can't read your files](#if-it-cant-read-your-files)
- [Watching away from home](#watching-away-from-home)
- [Settings](#settings)
- [Updating](#updating)
- [What it doesn't do](#what-it-doesnt-do)
- [When something goes wrong](#when-something-goes-wrong)

## What you need

- A computer or NAS that is on when you want to watch, with **Docker**. Docker runs programs in a closed box of their own, called a container. On a NAS it is usually an app you install from the NAS's own app store.
- A 64-bit processor, which nearly every NAS and PC has. Older NAS models and small boards with a 32-bit ARM processor can't run it.
- At least 1 GB of free memory while Docker builds the server, which it does once and again at each update. After that the server itself needs little: 256 MB is plenty for most libraries.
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
Add it in the app after that. Added sooner, it shows only what was found so far until you refresh. On a TV, close Yonto Player with **Force stop** in the TV's own settings and open it again.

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
5. For **Source**, choose to create a `docker-compose.yml`, and paste this, changing the part in capitals and, if yours is different, `/volume1/video`:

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

6. Go on to the end, leaving the web portal off, and choose to start the project once it is made. It builds the server first, which can take a small NAS a quarter of an hour or more. If it doesn't start by itself, select the project and choose **Action**, then **Build**, and then **Start**.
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
- **To hide a folder,** put an empty file called `.ignore` in it. A file called `.embyignore` hides only what it lists: one name or pattern on each line, such as `*-sample.mkv`. The server has to be allowed to read that file, or it can't read the folder either.
- **Everything else** goes under Other videos, such as clips from a phone, trailers and extras.

The names at the top (`Films` and `Shows`) can be anything.
[How to name movie and TV show files](https://player.yonto.app/docs/name-movie-and-tv-files/) has many more examples.

After you add a file, refresh in the app to see it, by pulling Home down on a phone. On a TV, use **Force stop** as [above](#start-it). Without that, the app can go on showing the list it has for a while.

## Several libraries

Without this you get **Films**, **Series** and **Other videos** from everything in the folder.
To have libraries of your own, such as *Kids* beside *Films*, add a setting for each:

```yaml
    environment:
      TOKEN: 'YOUR OWN PASSWORD'
      LIBRARY_1: 'Films|films|/media/Films'
      LIBRARY_2: 'Kids|mixed|/media/Kids|/media/More kids'
```

Each is a name, then `films`, `series` or `mixed`, then the folder or folders, with `|` between them.
The folders are written as the server sees them, so they start with `/media`, and capital letters matter.
The libraries show in the app in the order of their numbers, and one with no videos in it isn't shown.
In a `docker run` command, each is a line such as `-e LIBRARY_1='Films|films|/media/Films' \`.

Anything in a films library that isn't a film, or in a series library that isn't a series, is under **Other videos**.
A folder that is in none of your libraries isn't shown.

## Use the libraries you have in Emby

If you run Emby 4.8 or later, this server can show the same libraries, with the same names and in the same order.
Add two things under `volumes`:

1. **Emby's `data` folder**, as `/emby`. It is the folder called `data` inside Emby's own configuration folder, and there is a file called `library.db` in it. Give it that folder, not the whole configuration folder.
2. **Your video folders, with the lines Emby itself has** in its own compose file or `docker run` command, each with `:ro` added at the end.

```yaml
    volumes:
      - '/PATH/TO/EMBY/data:/emby:ro'
      - '/volume1/films:/mnt/share1:ro'
      - '/volume1/shows:/mnt/share2:ro'
```

If Emby isn't in Docker, or you want other paths here, say which of Emby's folders is which with `EMBY_PATHS`, with `;` between two:

```yaml
    environment:
      TOKEN: 'YOUR OWN PASSWORD'
      EMBY_PATHS: '/mnt/share1=/media/films;D:\TV=/media/tv'
```

The server never guesses. A folder it can't see is left out, and the log says which one and why.

- **It takes** each library's name, type, folders and place in the list, the file types it ignores, whether it is left out of search, and whether its NFO reader is off.
- **It leaves out** Emby's libraries of music, books and games, its collections and its live TV, since it is for videos in folders.
- **It doesn't take** users, passwords, API keys, what you have watched, collections, or the posters and descriptions Emby keeps in its own folders. It never opens the files Emby keeps passwords and keys in, and never writes to Emby's folder.
- **Everybody with the token sees every library,** also one Emby hides from some of its users.
- **An Emby update can change how Emby keeps its libraries.** If this server can't read them any more, it goes on with the ones it had until it starts again. Then it shows the `/media` folder as it is, and says so in its log.
- **Emby 4.8 keeps its list locked while it runs,** so the server makes a copy in the container's `/tmp` each time it has changed, and deletes the copy after reading it. If you run the container with `--read-only`, add `--tmpfs /tmp`, which takes as much memory as Emby's `library.db` is large. Later versions of Emby need neither.

If you set `LIBRARY_1` too, your own libraries are used and Emby's aren't read.

## The token

The token is the server's password.
The server doesn't start without one, since anybody on your network could otherwise see and play everything in the folder.

If that is what you want, for example on a network only you use, leave out `TOKEN` and set `OPEN` to `true` instead: `-e OPEN=true`, or `OPEN: 'true'` in a compose file.
Then leave **Auth token** empty in the app.
Never do this on a server that can be reached from the internet.

The address of each video and picture works without the token, because players can't send one.
It can't be guessed, but anybody you give it to can play that one file until you change the token.

After changing the token, type the new one in the app.
A film in Continue playing may then say it isn't available, as it may when the server's address changes: open the film's own page and play it from there, and it goes on from where you were.

## If it can't read your files

The server runs as a user with no special rights, so it can read only what everybody may read.
If the log says **This server isn't allowed to read**, run it as an account that can open your videos.
The log gives the line to add where it can tell whose they are.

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

If you already run a reverse proxy, a program that gives your servers a name and HTTPS (Synology's own, Caddy, nginx or Traefik), the server works behind it too:

- Give it a long token.
- Set `BEHIND_PROXY` to `true`. The server then takes the address, HTTPS and the path from what the proxy tells it. Do this only when everybody comes through the proxy, since anybody else could make those up.
- Also set `PUBLIC_URL` to the whole address you type in the app, such as `https://nas.example.com` or `https://example.com/media`, if the server is under a path like the second one, if the proxy is nginx, or if the library shows but posters and videos don't load. The app then uses that address at home as well.

## Settings

| Setting | What it does | If you leave it out |
|---|---|---|
| `TOKEN` | The password the app must send. At least 8 English letters and digits, with no spaces. Signs work too, but a `$` in a compose file has to be written `$$`. | The server doesn't start, unless `OPEN` is on. |
| `OPEN` | `true` lets anybody in without a token. | Off |
| `BEHIND_PROXY` | `true` when a reverse proxy is in front of the server. See [Watching away from home](#watching-away-from-home). | Off |
| `PUBLIC_URL` | The whole address the app reaches the server at, where a proxy doesn't tell it. | The address the app used |
| `PORT` | The port inside the container. You rarely need it: change the first number of `-p 8080:8080` instead. | `8080` |
| `HOST` | The address the server listens on. Leave it out in Docker. | Every address |
| `MEDIA_DIR` | The folder inside the container that your videos are in. | `/media` |
| `LIBRARY_1`, `LIBRARY_2`… | Libraries of your own. See [Several libraries](#several-libraries). | Emby's libraries if you gave it those, or else Films, Series and Other videos |
| `EMBY_DIR` | Where Emby's `data` folder is in the container. See [Use the libraries you have in Emby](#use-the-libraries-you-have-in-emby). | `/emby` |
| `EMBY_PATHS` | Where Emby's folders are in this container, such as `/mnt/share1=/media/films`. | The same paths as in Emby |

## Updating

Build it again, then replace the old one. Your films, and your place in them, are not kept in the server, so nothing is lost.

With Compose:

```sh
docker compose build --pull
docker compose up -d
```

On a Synology NAS, download the ZIP again, delete everything in the `yonto-media-server-main` folder but `docker-compose.yml`, and extract the new ZIP where you extracted the old one, so that its files land in that folder.
If you carried the image over from a computer, build and import it again instead.
Then, in Container Manager, select the project and choose **Action**, then **Stop**, **Build** and **Start**.

With plain Docker, run the `docker build` command from [Start it](#start-it) again, then `docker rm -f yonto-media`, then the same `docker run` command as before.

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
| The log says **There are more videos here than fit in this container's memory**, or **The memory ran out** | Give the container more memory. |
| The log says **Emby's library … is at …, which this container can't see** | Add the volume line Emby has for that folder, or set `EMBY_PATHS`. If it says **which EMBY_PATHS makes** another folder, check that part of `EMBY_PATHS`. |
| The log says **There is no library.db in /emby** | Give it the folder called `data` that is inside Emby's configuration folder. If that is the one it has, run the server as the user Emby runs as. |
| The log says **Emby's library.db couldn't be copied (AccessDeniedException)** | The server's user isn't allowed to read it. Run the server as the user Emby runs as: see [If it can't read your files](#if-it-cant-read-your-files). |
| The log says **Emby's library.db couldn't be read** | Emby was probably busy with it. The server tries again the next time it looks through your folders. |
| Docker says **port is already allocated** | Another program uses 8080. Change the first number, for example `8090:8080`. |
| The build stops with no clear reason | It has probably run out of memory. Close other programs, or build it on another computer. |
| The app can't connect | Check that the address starts with `http://` and ends with the port, that both are on the same network, and that a firewall on the server's machine lets the port through. Behind a reverse proxy, the address is the proxy's own, usually with `https://` and no port. Opening that address with `/health` after it, such as `http://ADDRESS:8080/health`, in a browser should show `"status":"ok"`. |
| The app says the sign-in is wrong | The token in the app isn't the one the server has. |
| The log says **Wrong tokens keep coming from** an address | Something there has the wrong token and is trying again and again. After 20, that address gets one try every 5 seconds, unless the right token has come from it before. If it is a device of yours, type the token again in its app. |
| The log says **A proxy passes requests on to this server** | See [Watching away from home](#watching-away-from-home). |
| A film is missing | Refresh in the app, or on a TV choose **Force stop** for Yonto Player in its settings and open it again. Then look under **Other videos**, and check the file's name. |
| A film won't play | Try it from the same device another way. The server sends the file as it is, so it is usually a format the device can't play. |

## For developers

It is written in Kotlin and speaks the open contract in [`contracts/content-source-http.md`](contracts/content-source-http.md), so any server that follows it can be a source in Yonto Player.
The JSON files beside it are the examples the tests hold the server to.
How names are read is in `naming/`, which is the code Yonto Player itself uses.

```sh
./gradlew test          # needs a JDK, and downloads JDK 25 for the build if you don't have it
docker build -t yonto-media-server .
```

This repository is exported from the one Yonto Player is developed in.
Issues and pull requests are welcome: [CONTRIBUTING.md](CONTRIBUTING.md) says what happens to them.

## Licence

MIT, see [LICENSE](LICENSE).
