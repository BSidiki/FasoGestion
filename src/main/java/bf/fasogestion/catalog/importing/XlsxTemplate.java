package bf.fasogestion.catalog.importing;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Petit classeur Excel (.xlsx) ecrit a la main : une feuille « Produits » (en-tetes en gras, colonnes
 * Reference et Code-barres au format Texte pour qu'Excel n'abime pas les codes-barres) et une feuille
 * « Aide ». Aucune bibliotheque externe.
 */
final class XlsxTemplate {

    private XlsxTemplate() {}

    /**
     * @param headers   en-tetes de la feuille Produits
     * @param examples  lignes d'exemple (textes ; une valeur numerique est ecrite comme nombre)
     * @param textCols  indices des colonnes au format Texte
     * @param help      lignes de la feuille Aide (premiere colonne en gras si la ligne a 2 cellules)
     */
    static byte[] build(List<String> headers, List<List<Object>> examples, List<Integer> textCols,
                        List<List<String>> help) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "[Content_Types].xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Default Extension="xml" ContentType="application/xml"/>
                    <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                    <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                    <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
                    </Types>""");
            put(zip, "_rels/.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                    </Relationships>""");
            put(zip, "xl/workbook.xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    <sheets><sheet name="Produits" sheetId="1" r:id="rId1"/><sheet name="Aide" sheetId="2" r:id="rId2"/></sheets>
                    </workbook>""");
            put(zip, "xl/_rels/workbook.xml.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                    <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                    <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                    </Relationships>""");
            // styles : 0 normal, 1 gras, 2 texte (format @)
            put(zip, "xl/styles.xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                    <fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>
                    <fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
                    <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
                    <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
                    <cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="49" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs>
                    </styleSheet>""");

            StringBuilder s1 = new StringBuilder(head());
            s1.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
            s1.append("<cols>");
            for (int c = 0; c < headers.size(); c++) {
                int width = c == 0 || c == headers.size() - 1 ? 32 : 16;
                s1.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"")
                        .append(width).append("\" customWidth=\"1\"");
                if (textCols.contains(c)) s1.append(" style=\"2\"");
                s1.append("/>");
            }
            s1.append("</cols><sheetData>");
            row(s1, 1, headers.stream().map(h -> (Object) h).toList(), 1, textCols);
            for (int i = 0; i < examples.size(); i++) row(s1, i + 2, examples.get(i), 0, textCols);
            s1.append("</sheetData></worksheet>");
            put(zip, "xl/worksheets/sheet1.xml", s1.toString());

            StringBuilder s2 = new StringBuilder(head());
            s2.append("<cols><col min=\"1\" max=\"1\" width=\"24\" customWidth=\"1\"/><col min=\"2\" max=\"2\" width=\"100\" customWidth=\"1\"/></cols><sheetData>");
            for (int i = 0; i < help.size(); i++) {
                List<String> h = help.get(i);
                s2.append("<row r=\"").append(i + 1).append("\">");
                for (int c = 0; c < h.size(); c++) {
                    cell(s2, i + 1, c, h.get(c), c == 0 && (h.size() == 2 || i == 0) ? 1 : 0);
                }
                s2.append("</row>");
            }
            s2.append("</sheetData></worksheet>");
            put(zip, "xl/worksheets/sheet2.xml", s2.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static String head() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">";
    }

    private static void row(StringBuilder sb, int r, List<Object> values, int style, List<Integer> textCols) {
        sb.append("<row r=\"").append(r).append("\">");
        for (int c = 0; c < values.size(); c++) {
            Object v = values.get(c);
            if (v == null) continue;
            int st = style != 0 ? style : textCols.contains(c) ? 2 : 0;
            if (v instanceof Number n && style == 0) {
                sb.append("<c r=\"").append(ref(c, r)).append("\"><v>").append(n).append("</v></c>");
            } else {
                cell(sb, r, c, v.toString(), st);
            }
        }
        sb.append("</row>");
    }

    private static void cell(StringBuilder sb, int r, int c, String text, int style) {
        sb.append("<c r=\"").append(ref(c, r)).append("\" t=\"inlineStr\"");
        if (style != 0) sb.append(" s=\"").append(style).append('"');
        sb.append("><is><t xml:space=\"preserve\">").append(escape(text)).append("</t></is></c>");
    }

    static String ref(int col, int row) {
        StringBuilder s = new StringBuilder();
        int c = col + 1;
        while (c > 0) {
            int m = (c - 1) % 26;
            s.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return s.append(row).toString();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
