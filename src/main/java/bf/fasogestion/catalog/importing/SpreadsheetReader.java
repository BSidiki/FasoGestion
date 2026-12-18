package bf.fasogestion.catalog.importing;

import bf.fasogestion.common.InvalidRequestException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Lecture d'un tableau (premiere feuille d'un classeur Excel .xlsx, ou fichier .csv) en lignes de
 * textes. Volontairement sans bibliotheque externe : un .xlsx est une archive zip de fichiers XML, et
 * seules les valeurs des cellules nous interessent (pas les formats, formules ni styles).
 *
 * <p>Protections : taille decompressee plafonnee (archive piegee), DTD et entites externes
 * desactivees dans le lecteur XML, nombre de lignes plafonne.
 */
public final class SpreadsheetReader {

    /** Taille maximale du fichier envoye. */
    public static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    /** Taille maximale d'un fichier XML une fois decompresse. */
    static final int MAX_XML_BYTES = 40 * 1024 * 1024;
    /** Nombre maximal de lignes lues (en-tete compris). */
    public static final int MAX_ROWS = 5001;

    private SpreadsheetReader() {}

    /** Lit le fichier selon son contenu (signature zip = Excel), le nom ne sert qu'aux messages. */
    public static List<List<String>> read(String filename, byte[] data) {
        if (data.length == 0) throw new InvalidRequestException("Le fichier est vide");
        if (data.length > MAX_FILE_BYTES) {
            throw new InvalidRequestException("Fichier trop gros (5 Mo au plus)");
        }
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        boolean zip = data.length > 4 && data[0] == 'P' && data[1] == 'K' && data[2] == 3 && data[3] == 4;
        boolean ole = data.length > 8 && (data[0] & 0xFF) == 0xD0 && (data[1] & 0xFF) == 0xCF;
        if (ole || name.endsWith(".xls")) {
            throw new InvalidRequestException("Ancien format Excel (.xls) non pris en charge : dans Excel, "
                    + "faire « Enregistrer sous » et choisir « Classeur Excel (.xlsx) » ou « CSV »");
        }
        if (name.endsWith(".ods")) {
            throw new InvalidRequestException("Format LibreOffice (.ods) non pris en charge : enregistrez le "
                    + "fichier au format .xlsx ou .csv");
        }
        return zip ? readXlsx(data) : readCsv(data);
    }

    // ------------------------------------------------------------------ CSV

    static List<List<String>> readCsv(byte[] data) {
        String text = decode(data);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
        char sep = detectSeparator(text);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"' && cell.isEmpty()) {
                quoted = true;
            } else if (c == sep) {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                row.add(cell.toString());
                cell.setLength(0);
                addRow(rows, row);
                row = new ArrayList<>();
            } else {
                cell.append(c);
            }
        }
        if (!cell.isEmpty() || !row.isEmpty()) {
            row.add(cell.toString());
            addRow(rows, row);
        }
        return rows;
    }

    private static void addRow(List<List<String>> rows, List<String> row) {
        if (rows.size() >= MAX_ROWS) {
            throw new InvalidRequestException("Trop de lignes : " + (MAX_ROWS - 1) + " produits au plus par fichier");
        }
        rows.add(row);
    }

    /** UTF-8 si le fichier est valide en UTF-8, sinon Windows-1252 (CSV enregistre par Excel en francais). */
    private static String decode(byte[] data) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            return new String(data, Charset.forName("windows-1252"));
        }
    }

    /** Separateur le plus frequent de la premiere ligne, hors guillemets : ; (Excel francais), , ou tabulation. */
    private static char detectSeparator(String text) {
        int semi = 0, comma = 0, tab = 0;
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (!quoted && (c == '\n' || c == '\r')) break;
            else if (!quoted && c == ';') semi++;
            else if (!quoted && c == ',') comma++;
            else if (!quoted && c == '\t') tab++;
        }
        if (tab > semi && tab > comma) return '\t';
        return comma > semi ? ',' : ';';
    }

    // ------------------------------------------------------------------ XLSX

    static List<List<String>> readXlsx(byte[] data) {
        Map<String, byte[]> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            int entries = 0;
            while ((e = zip.getNextEntry()) != null) {
                if (++entries > 2000) throw new InvalidRequestException("Classeur Excel illisible (trop de fichiers internes)");
                String n = e.getName();
                if (n.equals("xl/workbook.xml") || n.equals("xl/_rels/workbook.xml.rels")
                        || n.equals("xl/sharedStrings.xml") || n.startsWith("xl/worksheets/sheet")) {
                    parts.put(n, readCapped(zip));
                }
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw new InvalidRequestException("Classeur Excel illisible : enregistrez le fichier au format .xlsx ou .csv");
        }
        try {
            String sheet = firstSheetPath(parts);
            byte[] sheetXml = parts.get(sheet);
            if (sheetXml == null) throw new InvalidRequestException("Classeur Excel sans feuille de calcul");
            List<String> shared = parts.containsKey("xl/sharedStrings.xml")
                    ? sharedStrings(parts.get("xl/sharedStrings.xml")) : List.of();
            return sheetRows(sheetXml, shared);
        } catch (XMLStreamException ex) {
            throw new InvalidRequestException("Classeur Excel illisible : enregistrez le fichier au format .xlsx ou .csv");
        }
    }

    private static byte[] readCapped(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        long total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > MAX_XML_BYTES) throw new InvalidRequestException("Classeur Excel trop volumineux une fois ouvert");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static XMLStreamReader xml(byte[] bytes) throws XMLStreamException {
        XMLInputFactory f = XMLInputFactory.newFactory();
        f.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        f.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        f.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        return f.createXMLStreamReader(new ByteArrayInputStream(bytes));
    }

    /** Premiere feuille dans l'ordre du classeur (workbook.xml -> relation -> fichier). */
    private static String firstSheetPath(Map<String, byte[]> parts) throws XMLStreamException {
        String relId = null;
        if (parts.containsKey("xl/workbook.xml")) {
            XMLStreamReader r = xml(parts.get("xl/workbook.xml"));
            while (r.hasNext() && relId == null) {
                if (r.next() == XMLStreamConstants.START_ELEMENT && r.getLocalName().equals("sheet")) {
                    for (int i = 0; i < r.getAttributeCount(); i++) {
                        if (r.getAttributeLocalName(i).equals("id")) relId = r.getAttributeValue(i);
                    }
                }
            }
        }
        if (relId != null && parts.containsKey("xl/_rels/workbook.xml.rels")) {
            XMLStreamReader r = xml(parts.get("xl/_rels/workbook.xml.rels"));
            while (r.hasNext()) {
                if (r.next() == XMLStreamConstants.START_ELEMENT && r.getLocalName().equals("Relationship")
                        && relId.equals(r.getAttributeValue(null, "Id"))) {
                    String target = r.getAttributeValue(null, "Target");
                    if (target == null) break;
                    if (target.startsWith("/")) return target.substring(1);
                    return "xl/" + target;
                }
            }
        }
        return "xl/worksheets/sheet1.xml";
    }

    private static List<String> sharedStrings(byte[] bytes) throws XMLStreamException {
        List<String> out = new ArrayList<>();
        XMLStreamReader r = xml(bytes);
        StringBuilder current = null;
        int phonetic = 0;
        while (r.hasNext()) {
            int ev = r.next();
            if (ev == XMLStreamConstants.START_ELEMENT) {
                switch (r.getLocalName()) {
                    case "si" -> current = new StringBuilder();
                    case "rPh" -> phonetic++;
                    case "t" -> { if (current != null && phonetic == 0) current.append(r.getElementText()); }
                    default -> { }
                }
            } else if (ev == XMLStreamConstants.END_ELEMENT) {
                if (r.getLocalName().equals("si") && current != null) { out.add(current.toString()); current = null; }
                else if (r.getLocalName().equals("rPh")) phonetic--;
            }
        }
        return out;
    }

    private static List<List<String>> sheetRows(byte[] bytes, List<String> shared) throws XMLStreamException {
        List<List<String>> rows = new ArrayList<>();
        XMLStreamReader r = xml(bytes);
        List<String> row = null;
        int rowIndex = 0;
        String ref = null, type = null, value = null;
        StringBuilder inline = null;
        int nextCol = 0;
        while (r.hasNext()) {
            int ev = r.next();
            if (ev == XMLStreamConstants.START_ELEMENT) {
                switch (r.getLocalName()) {
                    case "row" -> {
                        String rn = r.getAttributeValue(null, "r");
                        int target = rn == null ? rowIndex + 1 : Integer.parseInt(rn);
                        while (rowIndex + 1 < target) { addRow(rows, new ArrayList<>()); rowIndex++; }
                        row = new ArrayList<>();
                        rowIndex = target;
                        nextCol = 0;
                    }
                    case "c" -> {
                        ref = r.getAttributeValue(null, "r");
                        type = r.getAttributeValue(null, "t");
                        value = null;
                        inline = null;
                    }
                    case "v" -> value = r.getElementText();
                    case "is" -> inline = new StringBuilder();
                    case "t" -> { if (inline != null) inline.append(r.getElementText()); }
                    default -> { }
                }
            } else if (ev == XMLStreamConstants.END_ELEMENT) {
                if (r.getLocalName().equals("c") && row != null) {
                    int col = ref == null ? nextCol : column(ref);
                    while (row.size() < col) row.add("");
                    row.add(cellText(type, value, inline, shared));
                    nextCol = col + 1;
                } else if (r.getLocalName().equals("row") && row != null) {
                    addRow(rows, row);
                    row = null;
                }
            }
        }
        return rows;
    }

    private static String cellText(String type, String value, StringBuilder inline, List<String> shared) {
        if ("inlineStr".equals(type)) return inline == null ? "" : inline.toString();
        if (value == null) return "";
        if ("s".equals(type)) {
            int i = Integer.parseInt(value.trim());
            return i >= 0 && i < shared.size() ? shared.get(i) : "";
        }
        if ("b".equals(type)) return "1".equals(value) ? "VRAI" : "FAUX";
        if ("str".equals(type) || "e".equals(type)) return value;
        // nombre : ecriture decimale simple (un code-barres 6001234500011 ne doit pas devenir 6.00E12)
        try {
            BigDecimal d = new BigDecimal(value.trim());
            String s = d.stripTrailingZeros().toPlainString();
            return s;
        } catch (NumberFormatException e) {
            return value;
        }
    }

    /** "B12" -> 1 (colonne A = 0). */
    static int column(String ref) {
        int col = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c < 'A' || c > 'Z') break;
            col = col * 26 + (c - 'A' + 1);
        }
        return Math.max(col - 1, 0);
    }
}
