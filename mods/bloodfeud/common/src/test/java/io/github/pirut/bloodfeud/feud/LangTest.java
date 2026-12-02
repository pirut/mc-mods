package io.github.pirut.bloodfeud.feud;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TRANSLATING.md: the language tables, Portuguese grammar for generated names, and English left as it was. */
class LangTest {
    private final Lang pt = Lang.of("pt_pt"), en = Lang.of("en_us");

    @Test
    void anyPortugueseIsEuropeanPortugueseAndTheRestEnglish() {
        assertEquals(Lang.PORTUGUESE, Lang.of("pt_br").code);
        assertEquals(Lang.ENGLISH, Lang.of("de_de").code);
        assertEquals(Lang.ENGLISH, Lang.of(null).code);
    }

    @Test
    void placesAgreeInGenderAndNumber() {
        assertEquals("Ravina Musgosa", pt.place("Mossy Ravine").name());
        assertEquals("Pântano Musgoso", pt.place("Mossy Marsh").name());
        assertEquals("Dunas Secas", pt.place("Dry Dunes").name());
        assertEquals("Túneis Afundados", pt.place("Sunken Tunnels").name());
        assertEquals("Dunas dos Ossos", pt.place("Bone Dunes").name());
        assertEquals("da Ravina Musgosa", pt.place("Mossy Ravine").with(pt, "de"));
        assertEquals("nos Túneis Afundados", pt.place("Sunken Tunnels").with(pt, "em"));
        assertEquals("Mossy Ravine", en.place("Mossy Ravine").with(en, null));
    }

    @Test
    void packTitlesJoinTheirPrepositions() {
        Lang.Noun clan = pt.packTitle("Mossy Ravine", Family.ROTTEN);
        assertEquals("o Clã da Ravina Musgosa", clan.with(pt, null));
        assertEquals("do Clã da Ravina Musgosa", clan.with(pt, "de"));
        assertEquals("ao Clã da Ravina Musgosa", clan.with(pt, "a"));
        assertEquals("pelo Ninho das Dunas Secas", pt.packTitle("Dry Dunes", Family.SPIDERS).with(pt, "por"));
        assertEquals("o Sabá do Lodaçal Imundo", pt.packTitle("Foul Bog", Family.WITCHES).with(pt, null));
        assertEquals("O Clã da Ravina Musgosa formou-se.", pt.fill("{0|cap} formou-se.", clan));
        // English as it always was
        assertEquals("the Mossy Ravine Pack", en.packTitle("Mossy Ravine", Family.ROTTEN).with(en, null));
        assertEquals("the Dry Dunes Nest", en.packTitle("Dry Dunes", Family.SPIDERS).with(en, "de"));
    }

    @Test
    void joinsEveryArticle() {
        assertEquals("à", Lang.join("a", 'f', false));
        assertEquals("às", Lang.join("a", 'f', true));
        assertEquals("aos", Lang.join("a", 'm', true));
        assertEquals("pelas", Lang.join("por", 'f', true));
        assertEquals("com o", Lang.join("com", 'm', false));
    }

    /** Every adjective and noun PlaceNames can put together has a Portuguese form. */
    @Test
    void everyPlaceWordIsTranslated() throws Exception {
        List<String> missing = new ArrayList<>();
        java.util.Random r = new java.util.Random(1);
        String[] biomes = {"", "swamp", "desert", "badlands", "snowy_plains", "nether_wastes", "dark_forest", "ocean",
                "mountains", "forest", "plains", "river"};
        for (int i = 0; i < 20000; i++) {
            String b = biomes[i % biomes.length];
            String name = PlaceNames.name(r, b, i % 7 == 0);
            if (pt.place(name).name().equals(name)) missing.add(name);
        }
        assertTrue(missing.isEmpty(), "no Portuguese for " + new java.util.TreeSet<>(missing));
    }

    @Test
    void epithetsAndNamesInPortuguese() {
        assertEquals("Grak the Unburied", en.bruteName("Grak", "the Unburied", Family.ROTTEN));
        String pt1 = pt.bruteName("Grak", "the Unburied", Family.ROTTEN);
        assertTrue(pt1.startsWith("Grak, o "), pt1);
        String witch = pt.bruteName("Mol", "the Unburied", Family.WITCHES);
        assertTrue(witch.startsWith("Mol, a "), witch);
        assertEquals("Grak Dente-de-Cascalho", pt.bruteName("Grak", "Gravel-Tooth", Family.ROTTEN));
        assertEquals("Grak the Strangest", pt.bruteName("Grak", "the Strangest", Family.ROTTEN).replace(",", ""),
                "an epithet the book doesn't have stays as it is");
    }

    /** Every English epithet has a Portuguese one at the same place. */
    @Test
    void everyEpithetIsTranslated() {
        Talk english = Talk.book();
        for (var e : english.pools().entrySet()) {
            if (!e.getKey().startsWith("epithets.") || e.getKey().equals("epithets.first") || e.getKey().equals("epithets.second")) continue;
            for (String ep : e.getValue()) {
                assertTrue(!pt.epithet(ep, false).equals(ep) || ep.equals("Hmmm"), e.getKey() + ": no Portuguese for " + ep);
            }
        }
    }

    @Test
    void reasonsInPortuguese() {
        assertEquals("quer vingança", pt.why("goes for revenge"));
        assertEquals("troca por pedra que lhe falta", pt.why("trades for stone it lacks"));
        assertEquals("fica na sua", pt.why("keeps to itself"));
        assertEquals("goes for revenge", en.why("goes for revenge"));
    }

    @Test
    void aMessageIsSavedAndReadInEitherLanguage() {
        Msg m = Msg.join(Msg.of("news.raid", new Msg.Clan("Mossy Ravine", Family.ROTTEN), new Msg.Clan("Dry Dunes", Family.SPIDERS),
                new Msg.Clan("Mossy Ravine", Family.ROTTEN)), Msg.of("news.raid.fell", new Msg.BruteName("Grak", "Gravel-Tooth", Family.SPIDERS)));
        String stored = m.encode();
        assertEquals("The Mossy Ravine Pack raided the Dry Dunes Nest. The Mossy Ravine Pack won. Grak Gravel-Tooth fell.",
                Msg.render(stored, en));
        assertEquals("O Clã da Ravina Musgosa fez uma incursão contra o Ninho das Dunas Secas. Venceu o Clã da Ravina Musgosa. "
                + "Grak Dente-de-Cascalho tombou.", Msg.render(stored, pt));
        assertEquals("an old line", Msg.render("an old line", pt), "a line saved before stays as it was");
        Msg d = Msg.of("news.decision", new Msg.Clan("Foul Bog", Family.WITCHES),
                Msg.of("deed.trade", new Msg.Term("res.stone"), new Msg.Term("res.ore"), new Msg.Clan("Mossy Ravine", Family.ROTTEN)),
                new Msg.Why("trades for ore it lacks"));
        assertEquals("The Foul Bog Coven traded stone for ore with the Mossy Ravine Pack: it trades for ore it lacks.", d.english());
        assertEquals("O Sabá do Lodaçal Imundo trocou pedra por minério com o Clã da Ravina Musgosa: troca por minério que lhe falta.",
                Msg.render(d.encode(), pt));
    }

    /** A pack's chronicle, written by the engine, reads in Portuguese too. */
    @Test
    void theEngineWritesChroniclesBothCanRead() {
        Feud f = new Feud(new java.util.Random(3));
        Brute b = f.rise("minecraft:zombie", Family.ROTTEN, "minecraft:overworld", 0, 0, null, null, null, null, 0);
        Pack p = f.form(b, (r, d, x, z) -> "Mossy Ravine", 0, 6);
        f.settlementNews(p, SettlementTier.CAMP);
        Pack.Event e = new Pack.Event(0, Feud.settlementNews(p, SettlementTier.OUTPOST).encode());
        assertEquals("The Mossy Ravine Pack has fortified its camp into an outpost.", e.text());
        assertEquals("O Clã da Ravina Musgosa fortificou o acampamento num posto avançado.", e.text(pt));
        assertEquals("Com as fileiras desfeitas, o acampamento do Clã da Ravina Musgosa caiu em ruínas.",
                Feud.ruinedNews(p, SettlementTier.CAMP).render(pt));
    }
}
