package com.example.adblocker;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Static checks on XML resources: large-text friendly controls and full Arabic coverage. */
public class AccessibilityResourcesTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String[] CONTROLS = {"Button", "RadioButton", "CheckBox", "EditText", "Spinner"};
    private static final Pattern DP = Pattern.compile("(\\d+)dp");

    private static File res(String path) {
        File moduleRelative = new File("src/main/res", path);
        return moduleRelative.exists() ? moduleRelative : new File("app/src/main/res", path);
    }

    private static Document parse(File file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(file);
    }

    @Test public void controlsGrowWithFontSizeAndKeepTouchTargets() throws Exception {
        File[] layouts = res("layout").listFiles((dir, name) -> name.endsWith(".xml"));
        assertTrue("layouts not found", layouts != null && layouts.length > 0);
        List<String> problems = new ArrayList<>();
        for (File layout : layouts) {
            Document doc = parse(layout);
            for (String tag : CONTROLS) {
                NodeList nodes = doc.getElementsByTagName(tag);
                for (int i = 0; i < nodes.getLength(); i++) {
                    Element control = (Element) nodes.item(i);
                    String where = layout.getName() + " " + tag + " "
                            + control.getAttributeNS(ANDROID, "id");
                    String height = control.getAttributeNS(ANDROID, "layout_height");
                    if (DP.matcher(height).matches())
                        problems.add(where + ": fixed height " + height + " clips large text");
                    String min = control.getAttributeNS(ANDROID, "minHeight");
                    Matcher m = DP.matcher(min);
                    if (!min.isEmpty() && (!m.matches() || Integer.parseInt(m.group(1)) < 48))
                        problems.add(where + ": minHeight " + min + " is below 48dp");
                }
            }
        }
        assertEquals(String.join("\n", problems), 0, problems.size());
    }

    @Test public void everyEnglishStringHasAnArabicTranslation() throws Exception {
        Set<String> english = names(res("values/strings.xml"));
        Set<String> arabic = names(res("values-ar/strings.xml"));
        Set<String> missing = new TreeSet<>(english);
        missing.removeAll(arabic);
        Set<String> extra = new TreeSet<>(arabic);
        extra.removeAll(english);
        assertEquals("missing Arabic strings", new TreeSet<String>(), missing);
        assertEquals("Arabic strings without English source", new TreeSet<String>(), extra);
    }

    /** Device QA: Arabic text mixed "5 دقائق" with "١٢"; keep one digit style. */
    @Test public void arabicStringsUseArabicIndicDigits() throws Exception {
        String xml = new String(java.nio.file.Files.readAllBytes(
                res("values-ar/strings.xml").toPath()), java.nio.charset.StandardCharsets.UTF_8);
        Matcher m = java.util.regex.Pattern.compile(
                "<(?:string name|item quantity)=\"([^\"]+)\"[^>]*>(.*?)</(?:string|item)>")
                .matcher(xml);
        Set<String> western = new TreeSet<>();
        while (m.find()) {
            String text = m.group(2)
                    .replaceAll("%\\d+\\$[a-z]|%[a-z]", "")  // format placeholders
                    .replaceAll("[A-Za-z]+\\d+", "");          // Latin tokens such as IPv4
            if (text.matches("(?s).*[0-9].*")) western.add(m.group(1));
        }
        assertEquals("Arabic strings with Western digits", new TreeSet<String>(), western);
    }

    /** Arabic needs zero/one/two/few/many/other; English needs one/other. */
    @Test public void pluralsAreTranslatedWithEveryArabicForm() throws Exception {
        Map<String, Set<String>> english = plurals(res("values/strings.xml"));
        Map<String, Set<String>> arabic = plurals(res("values-ar/strings.xml"));
        assertEquals("plurals without Arabic translation", english.keySet(), arabic.keySet());
        Set<String> arabicForms = new TreeSet<>(java.util.Arrays.asList(
                "zero", "one", "two", "few", "many", "other"));
        for (Map.Entry<String, Set<String>> e : english.entrySet()) {
            assertTrue(e.getKey() + " needs one and other in English",
                    e.getValue().containsAll(java.util.Arrays.asList("one", "other")));
            assertEquals(e.getKey() + " Arabic forms", arabicForms, arabic.get(e.getKey()));
        }
    }

    private static Map<String, Set<String>> plurals(File strings) throws Exception {
        Map<String, Set<String>> out = new java.util.TreeMap<>();
        NodeList nodes = parse(strings).getElementsByTagName("plurals");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element plural = (Element) nodes.item(i);
            Set<String> forms = new TreeSet<>();
            NodeList items = plural.getElementsByTagName("item");
            for (int j = 0; j < items.getLength(); j++)
                forms.add(((Element) items.item(j)).getAttribute("quantity"));
            out.put(plural.getAttribute("name"), forms);
        }
        return out;
    }

    private static Set<String> names(File strings) throws Exception {
        Set<String> out = new TreeSet<>();
        NodeList nodes = parse(strings).getElementsByTagName("string");
        for (int i = 0; i < nodes.getLength(); i++) {
            Element string = (Element) nodes.item(i);
            if (!"false".equals(string.getAttribute("translatable")))
                out.add(string.getAttribute("name"));
        }
        return out;
    }
}
