# CrystalHunt (Paper 26.3, Java 25)

## Installation
1. Alle Dateien dieses Ordners in ein GitHub-Repository hochladen (inklusive `.github/workflows/build.yml`).
2. Unter *Actions* den Lauf "Build CrystalHunt" abwarten, dann bei *Artifacts* `CrystalHunt` herunterladen (enthält `CrystalHunt.jar`).
3. Die JAR in den Ordner `plugins/` legen, Server (Java 25) starten.
4. `plugins/CrystalHunt/config.yml` anpassen, danach `/crystal reload`.

## Befehle
| Befehl | Wirkung |
|---|---|
| `/crystal` | Hauptmenü |
| `/crystal shop` | Crystal Shop |
| `/crystal stats` | Eigene Statistiken |
| `/crystal top` | Rangliste |
| `/crystal title [id\|off]` | Freigeschalteten Titel wählen |
| `/crystal particle [id\|off]` | Freigeschalteten Partikel-Effekt wählen |
| `/crystal reload` | Config neu laden (Admin) |
| `/crystal give <Spieler> <Kristall> <Anzahl>` | Kristalle geben (Admin) |
| `/crystal coins <give\|take\|set> <Spieler> <Zahl>` | Coins ändern (Admin) |
| `/crystal admin` | Admin-Menü |

| `/claimchunk` (`/claim`) | Chunk claimen, in dem du stehst (kostet Crystal-Coins, jeder weitere mehr) |
| `/chunk settings` | Menü: Claimen/Freigeben, Creeper-Explosionen, Explosionen, Feuer, PvP, Monster-Spawn |
| `/chunk trust <Spieler>` | Freund darf in all deinen Chunks bauen |
| `/chunk untrust <Spieler>` | Rechte wieder entziehen |
| `/chunk trusted` / `list` / `info` / `border` / `unclaim` | Liste, deine Chunks, Chunk-Info, Grenzen anzeigen, freigeben |

| `/crystalhunt luck start <Minuten> [Faktor]` | Glücks-Event: alle Drop-Chancen x Faktor, z. B. `luck start 5 10` (Admin) |
| `/crystalhunt luck stop` / `status` | Event beenden (Admin) / Status anzeigen |
| `/crystal recipes` | Rezepte der Crystal-Schmiede |
| `/crystal item <Spieler> <Item>` | Crystal-Schmiede-Item geben (Admin) |

Crystal-Schmiede: Schwert, Spitzhacke, Axt, Schaufel und Rüstung werden am Handwerkstisch aus Mythic- und
Legendary-Kristallen plus einem Netherite-Basis-Item gecraftet (siehe `crafting:` in der config.yml).
Die Items geben zusätzlich Drop-Chance (`chance-bonus`).

| `/linklive <Link>` | Live-Link speichern (Admin) |
| `/live` | Live-Link als klickbare Nachricht + Titel an alle schicken (Recht `crystalhunt.live`, Standard OP) |

Preis: `claims.base-price` + `claims.price-increase` je bereits geclaimtem Chunk (Standard 500, 750, 1000 ...).
Schalter-Standard in `claims.defaults` (false = geschützt). Daten liegen in `plugins/CrystalHunt/claims.yml`.

Rechte: `crystalhunt.claim` (alle), `crystalhunt.claim.bypass` (OP, überall bauen), `crystalhunt.use` (alle), `crystalhunt.admin` (OP).

## /support
`/support <Anliegen>` schickt die Nachricht an alle Online-Teammitglieder (Permission `crystalhunt.support.receive`, Standard: OP), speichert sie in `plugins/CrystalHunt/support.log` und schickt sie optional an einen Discord-Webhook (`support.discord-webhook`). Cooldown und Laengen in der `config.yml` unter `support:`.
