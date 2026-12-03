package io.github.pirut.biblestudy.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Short topical Bible studies. Each session is one or two passages to read and a question to think over, with room
 * to write an answer in the player's journal.
 */
public final class Studies {
    public record Session(String title, List<Passage> passages, String question) {
        public String summary() {
            List<String> s = new ArrayList<>();
            for (Passage p : passages) s.add(p.display());
            return String.join("; ", s);
        }
    }

    public record Study(String id, String name, String description, List<Session> sessions) {}

    public static final List<Study> ALL = List.of(
            new Study("who-is-jesus", "Who Is Jesus?", "Five scenes that show who Jesus is, from the Gospels and Paul's letters.", List.of(
                    s("The Word became flesh", "John 1:1-18", "John begins before creation. What does this passage say Jesus was doing \"in the beginning\", and why would that matter to John's readers?"),
                    s("Even the wind obeys him", "Mark 4:35-41", "The disciples ask, \"What manner of man is this?\" How would you answer them from what you read?"),
                    s("The resurrection and the life", "John 11:17-44", "Jesus weeps, then raises Lazarus. What do both moments tell you about him?"),
                    s("He humbled himself", "Philippians 2:5-11", "Paul calls us to have the same mind that was in Christ. What does that look like in an ordinary day?"),
                    s("He is risen", "Luke 24:1-12", "The women remember his words. Which of Jesus' words would you most want to remember?"))),
            new Study("prayer", "Learning to Pray", "What Jesus and the apostles teach about talking with God.", List.of(
                    s("The Lord's Prayer", "Matthew 6:5-15", "Go through the prayer line by line. Which line is hardest for you to pray honestly?"),
                    s("Keep on asking", "Luke 18:1-8", "Why do you think Jesus told a story about a judge who did not care, to teach about a God who does?"),
                    s("Instead of worry", "Philippians 4:4-7", "List what is on your mind today. What would it look like to bring each thing to God \"with thanksgiving\"?"),
                    s("You know me", "Psalms 139", "David prays to a God who knows him completely. Is that a comfort or a challenge to you, and why?"),
                    s("Praying together", "James 5:13-18", "James mentions prayer in trouble, in joy, in sickness and in sin. Who could you pray with or for this week?"))),
            new Study("faith", "Faith and Doubt", "What faith is, and how God meets people who struggle to believe.", List.of(
                    s("The substance of things hoped for", "Hebrews 11:1-16", "Pick one person in this chapter. What did faith cost them, and what did it look like in action?"),
                    s("Help my unbelief", "Mark 9:14-29", "The father says, \"I believe; help thou mine unbelief.\" Can belief and doubt live together? What does Jesus do with both?"),
                    s("Thomas", "John 20:24-31", "Jesus meets Thomas where he is. What questions would you bring to Jesus if you could?"),
                    s("Against hope, in hope", "Romans 4:18-25", "Abraham faced facts that looked impossible. Where in your life does God's promise look impossible right now?"),
                    s("Faith that works", "James 2:14-26", "James says faith without works is dead. What is one thing your faith could do this week?"))),
            new Study("grace", "Grace and Forgiveness", "God's undeserved kindness, and what it does to the people who receive it.", List.of(
                    s("The father runs", "Luke 15:11-32", "Which son do you relate to more, the younger or the elder? What does the father say to each?"),
                    s("By grace, through faith", "Ephesians 2:1-10", "Paul says we are saved \"not of works\" yet \"created... unto good works\". How do those fit together?"),
                    s("Seventy times seven", "Matthew 18:21-35", "Is there someone you find hard to forgive? What does this parable ask of you?"),
                    s("While we were yet sinners", "Romans 5:1-11", "When did God show his love, according to verse 8? What does that say about how he sees you today?"),
                    s("Walking in the light", "I John 1:5-10", "What does John promise to those who confess? Take a moment to do just that."))),
            new Study("peace", "Peace in Hard Times", "Passages for days of fear, worry and loss.", List.of(
                    s("The Lord is my shepherd", "Psalms 23", "Go through the psalm and notice every thing the shepherd does. Which one do you need most today?"),
                    s("Fear thou not", "Isaiah 41:8-13", "God gives reasons not to fear in this passage. Which one speaks to what you're facing?"),
                    s("Consider the lilies", "Matthew 6:25-34", "Jesus says tomorrow will take care of itself. What would change if you lived one day at a time?"),
                    s("Let not your heart be troubled", "John 14:1-27", "Jesus speaks these words the night before the cross. What kind of peace is he giving, in verse 27?"),
                    s("Treasure in jars of clay", "II Corinthians 4:7-18", "Paul lists troubles that did not crush him. What keeps him going, according to verses 16 to 18?"))),
            new Study("love", "The Way of Love", "What love is, according to Jesus and his apostles.", List.of(
                    s("Love is patient", "I Corinthians 13", "Put your own name in place of \"charity\" or \"love\" in verses 4 to 7. Which line is hardest to say?"),
                    s("God is love", "I John 4:7-21", "Where does our love come from, according to John? How does that change how we love others?"),
                    s("Who is my neighbour?", "Luke 10:25-37", "The Samaritan crossed a line others would not. Who might be your \"neighbour\" that you usually pass by?"),
                    s("By this shall all men know", "John 13:31-35", "Jesus says love is how people will recognise his followers. What would that look like in your world or server?"),
                    s("Let love be genuine", "Romans 12:9-21", "Paul gives a list of short commands. Pick two to practise this week."))));

    public static Study get(String id) {
        for (Study s : ALL) if (s.id.equals(id)) return s;
        return null;
    }

    private static Session s(String title, String passages, String question) {
        List<Passage> ps = new ArrayList<>();
        for (String p : passages.split(";")) ps.add(Passage.parse(p.trim()));
        return new Session(title, List.copyOf(ps), question);
    }

    private Studies() {}
}
