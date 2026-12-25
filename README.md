# Retro ROM Master — EN/PT

Open this folder in Android Studio (Koala+), let Gradle sync, run on a device (minSdk 26).

**MVP / Escopo do MVP**
- Folder picker via SAF (no storage permission) / Seleção de pasta via SAF
- Recursive scan, system detection by folder name or extension / Scan recursivo, detecção de sistema por pasta ou extensão
- MD5 + CRC32 hashing, cached (re-hashes only changed files) / Hash MD5 + CRC32 com cache
- Duplicates by MD5: view, delete one or "keep first" (always confirms) / Duplicadas por MD5: ver e apagar (sempre confirma)
- Library search, stats by system / Busca na biblioteca, estatísticas por sistema
- DAT verification (No-Intro/Redump XML): verified / to rename / not in DAT, rename from DAT
- Media scraper (libretro-thumbnails): covers + screenshots saved in media/, gamelist.xml updated
- Save backup & restore (zip of emulator save folders, safety copy before restore)
- Library icon size + cover display options
- Switchable visual styles (Classic, Minimal, Soft, Retro) in Settings
- ROM Doctor: remove duplicates, fix names, move to the right folder, delete empty files (asks before applying)
- Library by system (emulator) -> games; BIOS check by checksum (no downloads)
- Tags from names: PT-BR translations, hacks, Definitive/Redux (badges + filters)
- Genre + year from libretro-database (sort by year/genre, genre filter); compact top bar; BIOS scan progress
- Ratings (1-5 stars), Top 10 per system, "to discover" suggestions
- Import existing media (R36S/EmulationStation gamelist.xml, Imgs/images): links covers in place
- Automatic: scan on app open, scheduled save backup (daily/weekly, WorkManager)
- Region and language: filters in the library + optional organize-into-subfolders in ROM Doctor
- Folders per category in Settings + first-run folder prompt; generate gamelist.xml; DAT list with system; BIOS pack import; ZIP/7z extract + ZIP compress; background analysis on open
- Play from the app (emulator per system), play history + estimated play time, Played filter, sort by last played/most played
- English + Portuguese (res/values, res/values-pt)

**Next / Próximos:** collections & favorites, DAT (No-Intro/Redump) verification & renaming,
scraper + gamelist.xml, ROM Doctor (dry-run), save backup, BIOS detection by MD5.
