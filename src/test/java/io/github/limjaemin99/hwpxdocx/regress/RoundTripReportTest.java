package io.github.limjaemin99.hwpxdocx.regress;

import io.github.limjaemin99.hwpxdocx.testkit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import static io.github.limjaemin99.hwpxdocx.testkit.Assert.assertContains;
import static io.github.limjaemin99.hwpxdocx.testkit.Assert.assertEquals;
import static io.github.limjaemin99.hwpxdocx.testkit.Assert.assertTrue;

class RoundTripReportTest {

    private static Path copyDocs(String... names) throws IOException {
        Path dir = Files.createTempDirectory("roundtrip");
        for (String n : names) {
            Path target = dir.resolve(n);
            Files.createDirectories(target.getParent());
            try (InputStream in = RoundTripReportTest.class.getResourceAsStream("/docs/" + n)) {
                assertTrue(in != null);
                Files.copy(in, target);
            }
        }
        return dir;
    }

    private static void delete(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) s.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
        }
    }

    @Test
    void hwpxRoundTripCountsRestoredShapes() throws IOException {
        Path dir = copyDocs("hwpx/numbering.hwpx", "hwpx/kept-equation.hwpx");
        try {
            RoundTripReport.Line n = RoundTripReport.measure(dir, dir.resolve("hwpx/numbering.hwpx"));
            assertEquals(null, n.error);
            assertEquals(n.sourceChars, n.backChars);
            // 경고 문구가 바뀌어 정규식이 못 읽으면 0이 됨
            assertTrue(n.shaped > 0);
            assertEquals("100%", RoundTripReport.ratio(n));

            RoundTripReport.Line k = RoundTripReport.measure(dir, dir.resolve("hwpx/kept-equation.hwpx"));
            assertEquals(1, k.skipped);
            assertTrue(k.restored > 0);
        } finally {
            delete(dir);
        }
    }

    @Test
    void docxRowHasNoRestoreColumns() throws IOException {
        Path dir = copyDocs("docx/table-merge.docx");
        try {
            RoundTripReport.Line l = RoundTripReport.measure(dir, dir.resolve("docx/table-merge.docx"));
            assertEquals(null, l.error);
            assertEquals(1, l.tables);
            assertEquals("-", RoundTripReport.ratio(l));
        } finally {
            delete(dir);
        }
    }

    @Test
    void writesMarkdownFile() throws IOException {
        Path dir = copyDocs("hwpx/char-format.hwpx", "docx/footnote.docx");
        Path md = dir.resolve("out/report.md");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        try {
            int code = RoundTripReport.run(new String[] {"--docs", dir.toString(), "--out", md.toString()},
                    new PrintStream(out, true, "UTF-8"), new PrintStream(err, true, "UTF-8"));
            assertEquals(Regression.OK, code);
            List<String> lines = Files.readAllLines(md, StandardCharsets.UTF_8);
            assertEquals(4, lines.size());
            assertContains(lines.get(0), "되살린 비율");
            assertContains(lines.get(2), "docx/footnote.docx");
            assertContains(lines.get(3), "hwpx/char-format.hwpx");
        } finally {
            delete(dir);
        }
    }

    @Test
    void usageErrors() throws IOException {
        for (String[] args : Arrays.asList(new String[0], new String[] {"--docs"},
                new String[] {"--x", "y"}, new String[] {"--docs", "없는-폴더-roundtrip"})) {
            ByteArrayOutputStream err = new ByteArrayOutputStream();
            int code = RoundTripReport.run(args, new PrintStream(new ByteArrayOutputStream()),
                    new PrintStream(err, true, "UTF-8"));
            assertEquals(Regression.USAGE, code);
        }
    }
}
