# Bible Study

Craft a Holy Bible and read it in Minecraft, with the tools of a Bible app: bookmarks, highlights, notes, a verse of
the day, reading plans and Bible studies.

## Getting a Bible

Craft it from a **book** and a **gold ingot** (shapeless), or take it from the Tools & Utilities creative tab. Use it
(right-click) to open it.

## Translations

The jar holds no Bible text. The first time you open it, pick a translation to download: 98 public-domain (or CC0)
translations in 41 languages, from the [scrollmapper/bible_databases](https://github.com/scrollmapper/bible_databases)
collection, read from one fixed commit so the text never changes under you. English includes the Berean Standard
Bible, King James Version, Young's Literal Translation, American Standard Version, New Heart English Bible,
Douay-Rheims, Darby, Webster, the Geneva Bible and more; other languages include Reina-Valera (Spanish), Luther 1545, Elberfelder and Menge
(German), Martin, Darby and Crampon (French), the Chinese Union Version, the Japanese Kougo-yaku, the Korean Revised
Version, the Russian Synodal, the Clementine Vulgate (Latin) and many more. Bibles in right-to-left scripts (Hebrew, Syriac) and in scripts Minecraft's font can't shape (Malayalam,
Burmese) are left out for now.

Each download is about 8 MB and is kept as about 1.3 MB in `.minecraft/biblestudy/translations`. Shift-click a
downloaded translation to delete it. Downloads need an internet connection to `raw.githubusercontent.com`.

## What you can do

- **Read** a chapter at a time, a verse per line. Arrow keys or the arrows turn the page.
- **Click a verse** to bookmark it, highlight it in one of five colours, write a note on it, or copy it.
- **Verse of the day** on the front page, the same for everyone on the same date.
- **Reading streak**: days in a row you've read.
- **Search** by words ("love one another") or jump to a reference ("John 3:16", "ps 23", "1 jn 4").
- **Reading plans**: The Gospel of John (21 days), Mark (16), Proverbs in a month, Psalms in 30 days, the four
  Gospels in 40 days, the New Testament in 90 days and the Bible in a year. Pick one as your plan and today's
  reading shows on the front page; the reader walks you through the day and ticks it off.
- **Bible studies**: classic study books by real Bible teachers, all public domain and downloaded in game like the
  translations (kept in `.minecraft/biblestudy/studies`):
  - *Morning and Evening* by Charles H. Spurgeon (1865): a reading for every morning and evening of the year.
  - *The New Topical Text Book* by R. A. Torrey (1897): 618 topics laid out as points with the verses for each.
  - *Nave's Topical Bible* by Orville J. Nave (1896): 5,320 topics, people and places with every verse on each.

  Every verse reference opens in the reader. Tick off readings and topics as you go and keep a note on each.
  The texts come from [CollierTR/morning-and-evening-json](https://github.com/CollierTR/morning-and-evening-json)
  and [j86schroeder/topical-bible-search](https://github.com/j86schroeder/topical-bible-search), pinned to fixed
  commits.

Your bookmarks, highlights, notes, study notes and progress are kept on your own computer in `.minecraft/biblestudy/my-bible.json`,
so they follow you into every world and server. Nothing is sent anywhere.

## Servers

Install it on the server and on each player's game (the item is registered on both). Reading happens entirely on
the player's computer.
