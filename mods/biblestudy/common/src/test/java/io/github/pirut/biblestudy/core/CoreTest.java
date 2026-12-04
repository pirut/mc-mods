package io.github.pirut.biblestudy.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CoreTest {
    static final String SAMPLE = """
            {"translation": "T: Test", "books": [
              {"name": "Genesis", "chapters": [
                {"chapter": 1, "verses": [{"verse": 1, "text": "In the beginning God created the heaven and the earth."},
                                          {"verse": 2, "text": "  And the earth was without form, \\u00b6 and void. "}]},
                {"chapter": 2, "verses": [{"verse": 1, "text": "Thus the heavens and the earth were finished."}]}]},
              {"name": "Tobit", "chapters": [{"chapter": 1, "verses": [{"verse": 1, "text": ""}]}]},
              {"name": "John", "chapters": [
                {"chapter": 3, "verses": [{"verse": 16, "text": "For God so loved the world\\u2013"}]}]}
            ]}""";

    static Bible sample() throws Exception {
        return BibleFiles.readSourceJson("T", new StringReader(SAMPLE));
    }

    @Test
    void readsSourceAndDropsEmptyBooks() throws Exception {
        Bible b = sample();
        assertEquals(2, b.books().size());
        assertEquals("And the earth was without form, and void.", b.text(new Ref("Genesis", 1, 2)));
        assertEquals("For God so loved the world-", b.text(new Ref("John", 3, 16)));
    }

    @Test
    void savedFileRoundTrips() throws Exception {
        Bible b = sample();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BibleFiles.write(b, out);
        Bible back = BibleFiles.read("T", new ByteArrayInputStream(out.toByteArray()));
        assertEquals(b.verseCount(), back.verseCount());
        assertEquals(b.text(new Ref("Genesis", 2, 1)), back.text(new Ref("Genesis", 2, 1)));
        assertEquals(List.of(1, 2), back.book("Genesis").chapters().stream().map(Bible.Chapter::number).toList());
    }

    @Test
    void stepsAcrossBooks() throws Exception {
        Bible b = sample();
        assertEquals(Ref.chapter("Genesis", 2), b.next(Ref.chapter("Genesis", 1)));
        assertEquals(Ref.chapter("John", 3), b.next(Ref.chapter("Genesis", 2)));
        assertNull(b.next(Ref.chapter("John", 3)));
        assertEquals(Ref.chapter("Genesis", 2), b.previous(Ref.chapter("John", 3)));
        assertNull(b.previous(Ref.chapter("Genesis", 1)));
    }

    @Test
    void searchesWordsAndReferences() throws Exception {
        Bible b = sample();
        assertEquals(2, b.search("earth heaven", 10).size());
        assertEquals(new Ref("John", 3, 16), b.search("jn 3:16", 10).get(0).ref());
        assertEquals(new Ref("John", 3, 16), Bible.parseReference("john 3:16"));
        assertEquals(new Ref("I John", 4, 0), Bible.parseReference("1 John 4"));
        assertEquals(new Ref("Psalms", 23, 0), Bible.parseReference("psalm 23"));
        assertEquals(new Ref("Revelation of John", 21, 4), Bible.parseReference("Rev 21:4"));
    }

    @Test
    void refsAndPassagesParseBack() {
        Ref r = new Ref("Song of Solomon", 2, 4);
        assertEquals(r, Ref.parse(r.key()));
        assertEquals("1 Corinthians 13", Passage.parse("I Corinthians 13").display());
        Passage p = Passage.parse("John 1:1-18");
        assertEquals(1, p.from());
        assertEquals(18, p.to());
        assertEquals(p, Passage.parse(p.key()));
    }

    @Test
    void cjkGapsClosed() {
        assertEquals("「神愛世人，甚至將他的獨生子賜給他們", Text.clean("「 神 愛 世人，甚至 將他的獨生 子 賜給他們"));
        assertEquals("Dios es amor", Text.clean("Dios  es amor"));
    }

    @Test
    void plansCoverEveryChapterOnce() {
        for (Plans.Plan p : Plans.ALL) {
            Set<String> seen = new HashSet<>();
            for (List<Passage> day : p.days()) {
                assertFalse(day.isEmpty(), p.id());
                for (Passage ps : day) assertTrue(seen.add(ps.key()), p.id() + " repeats " + ps.key());
            }
        }
        assertEquals(1189, Plans.get("bible365").days().stream().mapToInt(List::size).sum());
        assertEquals(260, Plans.get("nt90").days().stream().mapToInt(List::size).sum());
        assertEquals("Genesis 1-3", Plans.get("bible365").summary(0));
    }

    @Test
    void topicalReferencesParse() throws Exception {
        List<Topical.Link> links = Topical.parseGroup("Joh 10:7, 9; 14:6");
        assertEquals(3, links.size());
        assertEquals(new Ref("John", 10, 7), links.get(0).ref());
        assertEquals(new Ref("John", 14, 6), links.get(2).ref());
        Topical.Link range = Topical.parseGroup("Heb 7:9-11").get(0);
        assertEquals(11, range.toVerse());
        assertEquals(new Ref("Jude", 1, 3), Topical.parseGroup("Jude 3").get(0).ref());
        String src = """
                {"topicId":"torrey:access-to-god","sourceTopic":"Access to God","rawText":"Is by Christ \\u2014 Joh 10:7, 9; Ro 5:2.","refGroups":["Joh 10:7, 9","Ro 5:2"],"seeAlso":["Prayer"]}
                {"topicId":"torrey:prayer","sourceTopic":"Prayer","rawText":"Commanded \\u2014 Mt 7:7.","refGroups":["Mt 7:7"],"seeAlso":[]}
                """;
        Topical t = Topical.readSource(new StringReader(src));
        assertEquals(2, t.topics().size());
        Topical.Topic access = t.get("torrey:access-to-god");
        assertEquals("Is by Christ", access.entries().get(0).text());
        assertEquals(3, access.entries().get(0).refs().size());
        assertSame(t.get("torrey:prayer"), t.named("prayer"));
        assertEquals(1, t.find("acc god").size());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        t.write(out);
        Topical back = Topical.read(new ByteArrayInputStream(out.toByteArray()));
        assertEquals(access, back.get("torrey:access-to-god"));
    }

    @Test
    void devotionalParses() throws Exception {
        String src = """
                {"1": {"1": {"morning": {"keyverse": "\\"They did eat.\\" \\u2014\\u2009Joshua 5:12",
                  "body": "January 1st\\u2009\\u2014\\u2009Morning Reading\\r\\n    \\"They did eat.\\" \\u2014 Joshua 5:12\\r\\n    \\n\\n    First paragraph.\\n\\n    Second paragraph."},
                 "evening": {"keyverse": "\\"We will rejoice.\\" \\u2014\\u2009Song of Solomon 1:4",
                  "body": "January 1st\\u2009\\u2014\\u2009Evening Reading\\r\\n    \\"We will rejoice.\\"\\r\\n    \\n\\n    Evening words."}}}}
                """;
        Devotional d = Devotional.readSource(new StringReader(src));
        Devotional.Day day = d.day(LocalDate.of(2027, 1, 1));
        assertNotNull(day);
        assertEquals(new Ref("Joshua", 5, 12), day.morning().ref());
        assertEquals(2, day.morning().paragraphs().size());
        assertEquals("First paragraph.", day.morning().paragraphs().get(0));
        assertEquals(new Ref("Song of Solomon", 1, 4), day.evening().ref());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out);
        assertEquals(day, Devotional.read(new ByteArrayInputStream(out.toByteArray())).day(LocalDate.of(2027, 1, 1)));
    }

    @Test
    void verseOfTheDayPointsAtRealBooks() {
        for (String v : VerseOfTheDay.VERSES) {
            Ref r = Ref.parse(v);
            assertNotNull(r, v);
            assertTrue(Books.inCanon(r.book()), v);
        }
        assertNotNull(VerseOfTheDay.forDate(LocalDate.of(2026, 12, 3)));
    }

    @Test
    void catalogLoads() {
        Catalog c = Catalog.builtIn();
        assertTrue(c.all().size() > 50);
        assertEquals("BSB", c.all().get(0).id());
        assertTrue(c.get("YLT").url().contains("/formats/json/YLT.json"));
        assertEquals("Spanish", c.languages("es_mx").get(0));
    }

    @Test
    void userDataKeepsStreakAndNotes(@TempDir Path dir) {
        Path f = dir.resolve("u.json");
        UserData u = UserData.load(f);
        LocalDate d = LocalDate.of(2026, 1, 1);
        u.read(Ref.chapter("John", 1), d);
        u.read(Ref.chapter("John", 2), d.plusDays(1));
        u.read(Ref.chapter("John", 3), d.plusDays(1));
        assertEquals(2, u.streak(d.plusDays(2)));
        assertEquals(0, u.streak(d.plusDays(3)));
        Ref v = new Ref("John", 3, 16);
        u.setNote(v, "  remember this  ");
        u.setHighlight(v, UserData.Color.GREEN);
        u.toggleBookmark(v);
        u.setPlanDay("john21", 3, true);
        UserData back = UserData.load(f);
        assertEquals("remember this", back.note(v));
        assertEquals(UserData.Color.GREEN, back.highlight(v));
        assertTrue(back.bookmarked(v));
        assertTrue(back.planDayDone("john21", 3));
        assertEquals(Ref.chapter("John", 3), back.lastRead());
    }

    @Test
    void damagedUserDataIsKeptAside(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("u.json");
        Files.writeString(f, "{ not json");
        UserData u = UserData.load(f);
        assertNull(u.translation());
        assertTrue(Files.exists(dir.resolve("u.json.damaged")));
    }
}
