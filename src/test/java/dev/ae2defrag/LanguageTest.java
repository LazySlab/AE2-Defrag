package dev.ae2defrag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

class LanguageTest {
    /** Every text, with the number of things to fill in. */
    private static Map<String, Integer> texts(String language) throws Exception {
        try (var file = LanguageTest.class.getResourceAsStream("/assets/ae2defrag/lang/" + language + ".lang")) {
            var all = new TreeMap<String, Integer>();
            var line = Pattern.compile("(?m)^([^=\\r\\n]+)=(.+)$").matcher(new String(file.readAllBytes(), StandardCharsets.UTF_8));
            while (line.find()) all.put(line.group(1), line.group(2).split("%s", -1).length - 1);
            assertTrue(all.containsKey("item.ae2defrag.defrag_cell.name"));
            assertTrue(all.containsKey("item.ae2defrag.secondary_defrag_cell.name"));
            return all;
        }
    }

    @Test void allLanguagesSayTheSame() throws Exception {
        try (var files = Files.list(Path.of(LanguageTest.class.getResource("/assets/ae2defrag/lang").toURI()))) {
            var languages = files.map(file -> file.getFileName().toString().replace(".lang", "")).toList();
            assertTrue(languages.size() >= 12, "Only " + languages);
            for (var language : languages) assertEquals(texts("en_US"), texts(language), language);
        }
    }
}
