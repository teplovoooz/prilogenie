package ru.local.attendance;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class WordReport {
    public static final String MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument";
    private static final int[] WIDTHS = {720, 3240, 2880, 2160};

    public static String filename(String input) {
        String base = input.trim();
        return base.toLowerCase(Locale.ROOT).endsWith(".docx") ? base : base + ".docx";
    }

    public static void write(OutputStream output, String title, List<List<String>> people) throws IOException {
        write(output, title, people, "Количество присутствующих: " + people.size(), new String[]{"№", "Фамилия", "Имя", "Группа"});
    }

    public static void write(OutputStream output, String title, List<List<String>> people, String total, String[] headers) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            entry(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>");
            entry(zip, "_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"" + OFFICE + "\" Target=\"word/document.xml\"/></Relationships>");
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            xml(zip, "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
                + paragraph(title, true) + paragraph(total, false)
                + "<w:tbl><w:tblPr><w:tblW w:w=\"9000\" w:type=\"dxa\"/><w:tblBorders>");
            for (String edge : new String[]{"top", "left", "bottom", "right", "insideH", "insideV"}) {
                xml(zip, "<w:" + edge + " w:val=\"single\" w:sz=\"4\" w:color=\"B4C7BF\"/>");
            }
            xml(zip, "</w:tblBorders></w:tblPr><w:tblGrid>");
            for (int width : WIDTHS) xml(zip, "<w:gridCol w:w=\"" + width + "\"/>");
            xml(zip, "</w:tblGrid>");
            row(zip, headers, true);
            int number = 0;
            for (List<String> person : people) {
                row(zip, new String[]{String.valueOf(++number), person.get(0), person.get(1), person.get(2)}, false);
            }
            xml(zip, "</w:tbl><w:sectPr/></w:body></w:document>");
            zip.closeEntry();
        }
    }

    private static void row(ZipOutputStream zip, String[] values, boolean header) throws IOException {
        xml(zip, header ? "<w:tr><w:trPr><w:tblHeader/></w:trPr>" : "<w:tr>");
        for (int i = 0; i < values.length; i++) {
            xml(zip, "<w:tc><w:tcPr><w:tcW w:w=\"" + WIDTHS[i] + "\" w:type=\"dxa\"/></w:tcPr>"
                + paragraph(values[i], header) + "</w:tc>");
        }
        xml(zip, "</w:tr>");
    }

    private static String paragraph(String text, boolean bold) {
        String escaped = text.replaceAll("[^\\x09\\x0A\\x0D\\x20-\\uD7FF\\uE000-\\uFFFD\\x{10000}-\\x{10FFFF}]", "")
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<w:p><w:r>" + (bold ? "<w:rPr><w:b/></w:rPr>" : "")
            + "<w:t xml:space=\"preserve\">" + escaped + "</w:t></w:r></w:p>";
    }

    private static void entry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        xml(zip, content);
        zip.closeEntry();
    }

    private static void xml(ZipOutputStream zip, String content) throws IOException {
        zip.write(content.getBytes(StandardCharsets.UTF_8));
    }
}
