package io.github.limjaemin99.hwpxdocx.internal.h2d;

import io.github.limjaemin99.hwpxdocx.ConvertOptions;
import io.github.limjaemin99.hwpxdocx.ConvertResult;
import io.github.limjaemin99.hwpxdocx.HwpxDocxConverter;
import io.github.limjaemin99.hwpxdocx.internal.SafeXml;
import io.github.limjaemin99.hwpxdocx.testkit.Test;
import io.github.limjaemin99.hwpxdocx.testkit.TestConvert;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static io.github.limjaemin99.hwpxdocx.internal.h2d.TestHwpx.charPr;
import static io.github.limjaemin99.hwpxdocx.internal.h2d.TestHwpx.para;
import static io.github.limjaemin99.hwpxdocx.internal.h2d.TestHwpx.run;
import static io.github.limjaemin99.hwpxdocx.internal.h2d.TestHwpx.t;
import static io.github.limjaemin99.hwpxdocx.testkit.Assert.assertEquals;
import static io.github.limjaemin99.hwpxdocx.testkit.Assert.assertTrue;

/** 조각을 보관하지 않은 문단의 모양 되살리기: 글 해시를 최장 공통 부분열로 맞춰 원본 문단·글자 모양 번호로 돌려놓음. */
class HwpxShapeRestoreTest {

    private static final String HP = "http://www.hancom.co.kr/hwpml/2011/paragraph";
    private static final String HH = "http://www.hancom.co.kr/hwpml/2011/head";

    private ConvertResult back;
    private Document section;
    private Document header;

    /** Word가 다루지 않는 condense 값으로 원본 문단 모양을 알아봄. */
    private static String paraPr(String id, int condense) {
        return "<hh:paraPr id=\"" + id + "\" tabPrIDRef=\"0\" condense=\"" + condense + "\" fontLineHeight=\"0\""
                + " snapToGrid=\"1\" suppressLineNumbers=\"0\" checked=\"0\">"
                + "<hh:heading type=\"NONE\" idRef=\"0\" level=\"0\"/>"
                + "<hh:lineSpacing type=\"PERCENT\" value=\"160\" unit=\"HWPUNIT\"/></hh:paraPr>";
    }

    /** 제1조·제3조는 문단 모양 1, 제2조는 2. 제2조 둘째 조각은 한컴 전용 글꼴. 사이사이 빈 줄 둘씩. */
    private static byte[] document() throws IOException {
        return new TestHwpx()
                .hangulFonts("한양신명조")
                .charPrs(charPr("0", 1000, "", ""), charPr("1", 1000, "", "").replace("hangul=\"0\"", "hangul=\"1\""))
                .paraPrs(paraPr("0", 0), paraPr("1", 25), paraPr("2", 40))
                .paragraphs(
                        para("1", run("0", t("제1조 목적"))),
                        para("0", run("0", t(""))),
                        para("0", run("0", t(""))),
                        para("2", run("0", t("제2조 ")), run("1", t("정의"))),
                        para("0", run("0", t(""))),
                        para("0", run("0", t(""))),
                        para("1", run("0", t("제3조 적용 범위"))))
                .toBytes();
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = z.getNextEntry()) != null) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                int n;
                while ((n = z.read(buf)) > 0) {
                    b.write(buf, 0, n);
                }
                m.put(e.getName(), b.toByteArray());
            }
        }
        return m;
    }

    private static byte[] zip(Map<String, byte[]> m) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : m.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private interface Edit {
        String apply(String documentXml);
    }

    private void roundTrip(Edit edit) throws IOException {
        roundTrip(document(), edit);
    }

    private void roundTrip(byte[] hwpx, Edit edit) throws IOException {
        ByteArrayOutputStream d = new ByteArrayOutputStream();
        TestConvert.hwpxToDocx(new ByteArrayInputStream(hwpx), d, ConvertOptions.defaults());
        Map<String, byte[]> m = unzip(d.toByteArray());
        String doc = new String(m.get("word/document.xml"), StandardCharsets.UTF_8);
        m.put("word/document.xml", edit.apply(doc).getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream h = new ByteArrayOutputStream();
        back = HwpxDocxConverter.docxToHwpx(new ByteArrayInputStream(zip(m)), h, null);
        Map<String, byte[]> hw = unzip(h.toByteArray());
        section = SafeXml.parse(new ByteArrayInputStream(hw.get("Contents/section0.xml")), "section");
        header = SafeXml.parse(new ByteArrayInputStream(hw.get("Contents/header.xml")), "header");
    }

    private Element paragraph(String startsWith) {
        NodeList ps = section.getElementsByTagNameNS(HP, "p");
        for (int i = 0; i < ps.getLength(); i++) {
            Element p = (Element) ps.item(i);
            if (p.getTextContent().startsWith(startsWith)) {
                return p;
            }
        }
        throw new AssertionError("문단 없음: " + startsWith);
    }

    private Element byId(String local, String id) {
        NodeList l = header.getElementsByTagNameNS(HH, local);
        for (int i = 0; i < l.getLength(); i++) {
            if (id.equals(((Element) l.item(i)).getAttribute("id"))) {
                return (Element) l.item(i);
            }
        }
        throw new AssertionError(local + " " + id + " 없음");
    }

    private String condense(String startsWith) {
        return byId("paraPr", paragraph(startsWith).getAttribute("paraPrIDRef")).getAttribute("condense");
    }

    /** 글이 "정의"인 조각의 한글 글꼴 이름. */
    private String fontOfDefinition() {
        NodeList runs = paragraph("제2조").getElementsByTagNameNS(HP, "run");
        for (int i = 0; i < runs.getLength(); i++) {
            Element r = (Element) runs.item(i);
            if ("정의".equals(r.getTextContent())) {
                Element ref = (Element) byId("charPr", r.getAttribute("charPrIDRef")).getElementsByTagNameNS(HH, "fontRef").item(0);
                String id = ref.getAttribute("hangul");
                NodeList faces = header.getElementsByTagNameNS(HH, "fontface");
                for (int j = 0; j < faces.getLength(); j++) {
                    Element ff = (Element) faces.item(j);
                    if ("HANGUL".equals(ff.getAttribute("lang"))) {
                        NodeList fs = ff.getElementsByTagNameNS(HH, "font");
                        for (int k = 0; k < fs.getLength(); k++) {
                            if (id.equals(((Element) fs.item(k)).getAttribute("id"))) {
                                return ((Element) fs.item(k)).getAttribute("face");
                            }
                        }
                    }
                }
            }
        }
        throw new AssertionError("'정의' 조각 없음");
    }

    /** 문단 하나({@code text}로 시작하는 Word 문단)의 시작 자리. */
    private static int wordParagraph(String doc, String text) {
        return doc.lastIndexOf("<w:p>", doc.indexOf(text));
    }

    @Test
    void unchangedDocumentGetsOriginalShapes() throws Exception {
        roundTrip(doc -> doc);
        assertEquals("25", condense("제1조"));
        assertEquals("40", condense("제2조"));
        assertEquals("25", condense("제3조"));
        assertEquals("한양신명조", fontOfDefinition());
        boolean warned = false;
        for (String w : back.getWarnings()) {
            warned |= w.startsWith("글이 그대로인 문단 ") && w.endsWith("개의 모양을 보관한 원본 모양으로 되살림");
        }
        assertTrue(warned);
    }

    /** 빈 줄 사이에 문단을 넣어도 뒤쪽 문단이 밀려 다른 원본에 맞춰지지 않음. */
    @Test
    void insertedParagraphBetweenBlankLines() throws Exception {
        roundTrip(doc -> {
            int at = doc.lastIndexOf("<w:p>", wordParagraph(doc, "제2조") - 1);
            return doc.substring(0, at) + "<w:p><w:r><w:t>새 문단</w:t></w:r></w:p>" + doc.substring(at);
        });
        assertEquals("25", condense("제1조"));
        assertEquals("40", condense("제2조"));
        assertEquals("25", condense("제3조"));
        assertEquals("0", condense("새 문단"));
        assertEquals("한양신명조", fontOfDefinition());
    }

    /** 빈 줄 하나를 지워도 뒤쪽 문단은 제 원본에 맞춰짐. */
    @Test
    void deletedBlankLine() throws Exception {
        roundTrip(doc -> {
            int third = wordParagraph(doc, "제3조");
            int blank = doc.lastIndexOf("<w:p>", third - 1);
            return doc.substring(0, blank) + doc.substring(third);
        });
        assertEquals("40", condense("제2조"));
        assertEquals("25", condense("제3조"));
        assertEquals("한양신명조", fontOfDefinition());
    }

    /** 원본 쪽 나눔(hp:p pageBreak)은 Word에서 문단 앞 쪽 나눔이 됨. 원본 문단 모양에는 없으므로 모양을 돌려놓아도 쪽 나눔은 남아야 함. */
    @Test
    void pageBreakSurvivesOriginalShape() throws Exception {
        byte[] hwpx = new TestHwpx()
                .charPrs(charPr("0", 1000, "", ""))
                .paraPrs(paraPr("0", 0), paraPr("1", 25))
                .paragraphs(
                        para("1", run("0", t("제1장 총강"))),
                        para("1", run("0", t("제2장 국민"))).replace("pageBreak=\"0\"", "pageBreak=\"1\""),
                        para("1", run("0", t("제38조 납세"))))
                .toBytes();
        roundTrip(hwpx, doc -> doc);
        assertEquals("25", condense("제2장"));
        assertEquals("1", paragraph("제2장").getAttribute("pageBreak"));
        assertEquals("0", paragraph("제38조").getAttribute("pageBreak"));
    }

    @Test
    void editedParagraphKeepsConvertedShape() throws Exception {
        roundTrip(doc -> doc.replace("정의</w:t>", "정의(고침)</w:t>"));
        assertEquals("0", condense("제2조"));
        assertEquals("25", condense("제1조"));
        assertEquals("25", condense("제3조"));
    }
}
