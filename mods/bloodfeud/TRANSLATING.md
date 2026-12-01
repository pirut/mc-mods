# Translating Blood Feud

Blood Feud speaks English and European Portuguese. Each player sees it in their own game language (Portuguese for any
Portuguese, English for every other one), or in the language the `language` setting names (`auto`, `en_us`,
`pt_pt`). The text is written on the server, so players without the mod installed see it translated too.

## Where the words are

All in `common/src/main/resources/bloodfeud/`:

| File | What |
| --- | --- |
| `lang/<code>.lang` | The engine: news and chronicles, names of places and packs, ranks, settlement levels, traits, scars, a pack's mind, the reasons for its choices |
| `lang/<code>.game.lang` | The game: chat, titles, boss bars, relics, the map, stashes, words for Brutes' lines |
| `lang/<code>.commands.lang` | `/bloodfeud` replies |
| `lang/<code>.ledger.lang` | The Ledger book |
| `lang/<code>.screen.lang` | The Ledger screen (needs the mod on the client) |
| `lines.txt`, `lines_<code>.txt` | What Brutes say, and their epithets |

A table is `key=text` lines in UTF-8; `#` starts a comment. A key a language lacks falls back to English. `{0}`,
`{1}`... are blanks filled by the game. A blank can join a Portuguese preposition to its noun's article: `{0|de}`
gives "do Clã da Ravina Musgosa", `{0|a}` "ao", `{0|em}` "no", `{0|por}` "pelo", `{0|com}` "com o"; `{0|cap}`
starts with a capital. In English the preposition stays in the text and a noun that takes one gets "the".

## How names work

- **Places** are kept in English ("Mossy Ravine") and put together in the reader's language from their two words:
  `place.noun.Ravine=f Ravina` (gender, `p` for a plural noun, then the word) and
  `place.adj.Mossy=Musgoso Musgosa Musgosos Musgosas` (masculine, feminine, and their plurals; `*` for a phrase that
  doesn't change, `*dos Ossos`).
- **Packs** are "the Mossy Ravine Pack" / "o Clã da Ravina Musgosa" (`pack.word*`).
- **Epithets** are kept in English and found in `lines_<code>.txt` by their place: every `[epithets.*]` pool there
  has exactly as many lines as the English one, in the same order, as `masculine|feminine` or one form (the feminine
  is for witches). Made-up ones ("Gravel-Tooth") join `[epithets.first]` and `[epithets.second]` the way
  `epithet.made` says ("Dente-de-Cascalho").
- **Words with grammar** (`term.<key>`): `m`/`f`, then `p` for a plural and `a` for one that takes an article.

## What is kept, and how

- News and a pack's chronicle are kept as **what happened** (a key and its words, `feud/Msg.java`), not as text, so a
  chronicle reads in each player's language. Lines saved before stay in English, as they were.
- What every player sees alike (a Brute's name over its head, a boss bar, a weapon's name, a stash's name) is in the
  setting's language or, with `auto`, the one most players online speak.
- An item's name in a line ("com Espada de Ferro na mão") is sent as the game's own translatable name, so the player's
  game names it.
- Left in English on purpose: log lines, the commands' own words (`/bloodfeud packs`), the test bridge
  (`/bloodfeud bridge`), and a stolen item's name remembered from before (lines that bring it up wait for a new theft).

## Adding a language

1. Copy every `lang/en_us*.lang` to `lang/<code>*.lang` and translate the texts (keep the keys and the blanks).
2. Copy `lines.txt` to `lines_<code>.txt`: dialogue pools freely, epithet pools line for line.
3. In `feud/Lang.java`, `Lang.of` maps a game language code to a table: add the new one there. If the language joins
   prepositions to articles, `Lang.join` and `Lang.Noun.with` say how.
4. `LangTest` checks the grammar and that every place and epithet has a translation; add the same checks for the new
   language.
