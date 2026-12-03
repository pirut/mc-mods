package io.github.pirut.biblestudy.core;

import java.time.LocalDate;
import java.util.List;

/** A well-loved verse for each day, the same for every player on the same date. */
public final class VerseOfTheDay {
    static final List<String> VERSES = List.of(
            "John 3:16", "Psalms 23:1", "Philippians 4:13", "Jeremiah 29:11", "Romans 8:28", "Proverbs 3:5",
            "Isaiah 40:31", "Joshua 1:9", "Matthew 11:28", "Psalms 46:1", "II Corinthians 5:17", "Galatians 5:22",
            "Romans 12:2", "Philippians 4:6", "Hebrews 11:1", "I John 4:19", "Psalms 119:105", "Matthew 6:33",
            "Romans 5:8", "Ephesians 2:8", "Isaiah 41:10", "Lamentations 3:22", "Lamentations 3:23", "Micah 6:8",
            "Psalms 37:4", "Proverbs 16:3", "Matthew 5:16", "John 14:6", "John 14:27", "John 15:5", "John 1:1",
            "Romans 15:13", "I Corinthians 13:4", "I Corinthians 10:13", "Colossians 3:23", "II Timothy 1:7",
            "Hebrews 12:1", "James 1:5", "I Peter 5:7", "I John 1:9", "Psalms 27:1", "Psalms 34:8", "Psalms 51:10",
            "Psalms 91:1", "Psalms 103:2", "Psalms 118:24", "Psalms 139:14", "Psalms 145:18", "Isaiah 26:3",
            "Isaiah 53:5", "Isaiah 55:8", "Deuteronomy 31:6", "Numbers 6:24", "Zephaniah 3:17", "Nahum 1:7",
            "Matthew 5:9", "Matthew 7:7", "Matthew 28:20", "Mark 10:27", "Luke 1:37", "Luke 6:31", "John 8:12",
            "John 10:10", "John 11:25", "John 16:33", "Acts 1:8", "Romans 10:9", "Romans 8:38", "Romans 6:23",
            "Galatians 2:20", "Ephesians 4:32", "Philippians 1:6", "Philippians 4:8", "Colossians 3:2",
            "I Thessalonians 5:16", "I Thessalonians 5:18", "Hebrews 13:5", "Hebrews 4:16", "James 1:22",
            "I Peter 3:15", "I John 3:18", "Revelation of John 21:4", "Proverbs 18:10", "Proverbs 4:23",
            "Ecclesiastes 3:1", "Psalms 16:11", "Psalms 19:14", "Psalms 32:8", "Psalms 56:3", "Psalms 121:1",
            "Genesis 1:1", "Exodus 14:14", "Joshua 24:15", "I Samuel 16:7", "Nehemiah 8:10");

    public static Ref forDate(LocalDate date) {
        int i = Math.floorMod(date.toEpochDay(), VERSES.size());
        return Ref.parse(VERSES.get(i));
    }

    private VerseOfTheDay() {}
}
