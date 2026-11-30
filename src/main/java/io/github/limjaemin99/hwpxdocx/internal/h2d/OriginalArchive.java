package io.github.limjaemin99.hwpxdocx.internal.h2d;

import io.github.limjaemin99.hwpxdocx.ConvertException;
import io.github.limjaemin99.hwpxdocx.internal.SafeXml;
import io.github.limjaemin99.hwpxdocx.internal.TextHash;
import io.github.limjaemin99.hwpxdocx.internal.Xml;
import io.github.limjaemin99.hwpxdocx.internal.hwpx.HwpxHeader;
import io.github.limjaemin99.hwpxdocx.internal.hwpx.HwpxPackage;
import org.w3c.dom.Attr;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 변환에서 건너뛴 요소가 든 본문 문단의 원본 hp:p와, 본문 문단마다 글 해시·원본 모양 번호를 모아 DOCX 사용자 정의 XML 파트로 만든다.
 * 원본 조각은 XML 글자로 넣는다. Word가 파트 안 XML을 해석하거나 이름공간을 바꾸지 않게 하려는 것.
 */
final class OriginalArchive {

    static final String NS = "urn:io.github.limjaemin99:hwpx-docx:original:1";
    /** Word에서 '_'로 시작하는 책갈피는 숨은 책갈피라 사용자에게 보이지 않음. */
    static final String BOOKMARK_PREFIX = "_hwpx_";

    private static final Pattern W_T = Pattern.compile("<w:t(?:\\s[^>]*)?>([^<]*)</w:t>");
    private static final Pattern XML_DECL = Pattern.compile("^\\s*<\\?xml[^>]*\\?>\\s*");

    private final StringBuilder items = new StringBuilder();
    private final StringBuilder bins = new StringBuilder();
    private final StringBuilder shapes = new StringBuilder();
    private final Set<String> binIds = new HashSet<String>();
    private int count;
    private int shapeCount;

    boolean isEmpty() {
        return count == 0 && shapeCount == 0;
    }

    int size() {
        return count;
    }

    /**
     * 원본 문단 하나를 담고 책갈피 번호를 돌려준다.
     *
     * @param docxText 이 문단에서 나온 Word 문단들의 글자 (되살릴 때 고쳐졌는지 비교)
     */
    int add(Element p, String docxText, HwpxPackage pkg) throws ConvertException {
        keepBinData(p, pkg);
        int n = ++count;
        items.append("<p n=\"").append(n).append("\" ns=\"").append(Xml.attr(namespaces(p))).append("\" text=\"")
                .append(Xml.attr(docxText)).append("\">").append(Xml.text(serialize(p))).append("</p>");
        return n;
    }

    /**
     * 본문 문단 하나에서 나온 Word 본문 블록마다 글 해시를 담는다. 블록이 Word 문단 하나뿐이면 원본 문단 모양 번호와
     * 글자 모양 번호·글자 수도 담는다 (되살릴 때 글이 그대로인 문단의 모양을 원본으로 돌려놓음).
     */
    void shapes(Element p, CharSequence word) {
        List<String> blocks = blocks(word);
        for (String b : blocks) {
            shapeCount++;
            shapes.append("<s h=\"").append(b == null ? TextHash.TABLE : TextHash.of(docxText(b))).append('"');
            if (blocks.size() == 1 && b != null) {
                shapes.append(" p=\"").append(Xml.attr(p.getAttribute("paraPrIDRef"))).append('"');
                String runs = runs(p, docxText(b));
                if (runs != null) {
                    shapes.append(" r=\"").append(Xml.attr(runs)).append('"');
                }
            }
            shapes.append("/>");
        }
    }

    /** "글자모양:글자수,…". hp:t 글자를 이어 붙인 것이 Word 글과 다르면(특수 공백 등) 글자 위치를 맞출 수 없어 null. */
    private static String runs(Element p, String text) {
        StringBuilder r = new StringBuilder();
        StringBuilder all = new StringBuilder();
        for (Node n = p.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element) || !HwpxHeader.NS_HP.equals(n.getNamespaceURI()) || !"run".equals(n.getLocalName())) {
                continue;
            }
            StringBuilder t = new StringBuilder();
            for (Node c = n.getFirstChild(); c != null; c = c.getNextSibling()) {
                if (c instanceof Element && HwpxHeader.NS_HP.equals(c.getNamespaceURI()) && "t".equals(c.getLocalName())) {
                    for (Node x = c.getFirstChild(); x != null; x = x.getNextSibling()) {
                        if (x.getNodeType() == Node.TEXT_NODE || x.getNodeType() == Node.CDATA_SECTION_NODE) {
                            t.append(x.getNodeValue());
                        }
                    }
                }
            }
            r.append(r.length() == 0 ? "" : ",").append(((Element) n).getAttribute("charPrIDRef")).append(':').append(t.length());
            all.append(t);
        }
        return r.length() > 0 && all.toString().equals(text) ? r.toString() : null;
    }

    /** 본문 자리 블록: Word 문단 XML, 표는 null. 표 안 문단은 표에 딸림. */
    static List<String> blocks(CharSequence xml) {
        String s = xml.toString();
        List<String> l = new ArrayList<String>();
        int i = 0;
        while (true) {
            int p = s.indexOf("<w:p>", i);
            int e = s.indexOf("<w:p/>", i);
            int t = s.indexOf("<w:tbl>", i);
            int at = min(min(p, e), t);
            if (at < 0) {
                return l;
            }
            if (at == t) {
                int depth = 0;
                int j = t;
                while (j >= 0) {
                    int open = s.indexOf("<w:tbl>", j);
                    int close = s.indexOf("</w:tbl>", j);
                    if (close < 0) {
                        return l;
                    }
                    if (open >= 0 && open < close) {
                        depth++;
                        j = open + 7;
                    } else {
                        depth--;
                        j = close + 8;
                        if (depth == 0) {
                            break;
                        }
                    }
                }
                l.add(null);
                i = j;
            } else if (at == e) {
                l.add("");
                i = e + 6;
            } else {
                int end = s.indexOf("</w:p>", p);
                if (end < 0) {
                    return l;
                }
                l.add(s.substring(p, end + 6));
                i = end + 6;
            }
        }
    }

    private static int min(int a, int b) {
        return a < 0 ? b : b < 0 ? a : Math.min(a, b);
    }

    /** 조각이 가리키는 그림 등 BinData 파일. 되살릴 때 새 HWPX에 다시 넣음. 파일이 없는 참조는 되살릴 때 걸러짐. */
    private void keepBinData(Element p, HwpxPackage pkg) {
        org.w3c.dom.NodeList all = p.getElementsByTagName("*");
        for (int i = -1; i < all.getLength(); i++) {
            Element e = i < 0 ? p : (Element) all.item(i);
            String id = e.getAttribute("binaryItemIDRef");
            if (id.isEmpty() || !binIds.add(id)) {
                continue;
            }
            String[] item = pkg.item(id);
            byte[] data = item == null ? null : pkg.get(item[0]);
            if (data != null) {
                bins.append("<bin id=\"").append(Xml.attr(id)).append("\" href=\"").append(Xml.attr(item[0]))
                        .append("\" type=\"").append(Xml.attr(item[1])).append("\">")
                        .append(Base64.getEncoder().encodeToString(data)).append("</bin>");
            }
        }
    }

    /** 사용자 정의 XML 파트 본문. 원본 header.xml도 함께 둠 (되살린 조각이 가리키는 모양 정의를 옮겨 붙일 때 씀). */
    String itemXml(byte[] headerXml) {
        String header = headerXml == null ? "" : XML_DECL.matcher(new String(headerXml, StandardCharsets.UTF_8)).replaceFirst("");
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><original xmlns=\"" + NS
                + "\" version=\"1\"><header>" + Xml.text(header) + "</header>" + items + bins + shapes + "</original>";
    }

    /** itemID는 내용에서 만든 이름 기반 UUID라 같은 입력이면 같은 결과가 나옴. */
    static String itemPropsXml(String itemXml) {
        String id = UUID.nameUUIDFromBytes(itemXml.getBytes(StandardCharsets.UTF_8)).toString().toUpperCase(Locale.ROOT);
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?><ds:datastoreItem ds:itemID=\"{" + id
                + "}\" xmlns:ds=\"http://schemas.openxmlformats.org/officeDocument/2006/customXml\">"
                + "<ds:schemaRefs><ds:schemaRef ds:uri=\"" + NS + "\"/></ds:schemaRefs></ds:datastoreItem>";
    }

    /** Word 문단 XML 조각의 글자. w:t 안 글자만 이어 붙임. */
    static String docxText(CharSequence xml) {
        StringBuilder b = new StringBuilder();
        Matcher m = W_T.matcher(xml);
        while (m.find()) {
            b.append(unescape(m.group(1)));
        }
        return b.toString();
    }

    private static String unescape(String s) {
        if (s.indexOf('&') < 0) {
            return s;
        }
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&amp;", "&");
    }

    /** 조각을 따로 읽을 수 있게 조상까지 포함한 이름공간 선언을 모음. */
    private static String namespaces(Element p) {
        Map<String, String> decl = new TreeMap<String, String>();
        for (Node n = p; n instanceof Element; n = n.getParentNode()) {
            NamedNodeMap attrs = n.getAttributes();
            for (int i = 0; i < attrs.getLength(); i++) {
                Attr a = (Attr) attrs.item(i);
                if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(a.getNamespaceURI()) && !decl.containsKey(a.getName())) {
                    decl.put(a.getName(), a.getValue());
                }
            }
        }
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : decl.entrySet()) {
            b.append(b.length() == 0 ? "" : " ").append(e.getKey()).append("=\"").append(Xml.attr(e.getValue())).append('"');
        }
        return b.toString();
    }

    private static String serialize(Element p) throws ConvertException {
        try {
            Transformer t = SafeXml.newTransformer();
            t.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            t.setOutputProperty(OutputKeys.INDENT, "no");
            StringWriter w = new StringWriter();
            t.transform(new DOMSource(p), new StreamResult(w));
            return w.toString();
        } catch (TransformerException e) {
            throw new ConvertException("원본 문단을 보관할 수 없음 (" + e.getMessage() + ")", e);
        }
    }
}
