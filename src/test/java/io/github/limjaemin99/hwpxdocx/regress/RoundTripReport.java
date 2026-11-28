package io.github.limjaemin99.hwpxdocx.regress;

import io.github.limjaemin99.hwpxdocx.ConvertResult;
import io.github.limjaemin99.hwpxdocx.HwpxDocxConverter;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 왕복 측정표: 폴더 안 문서마다 반대 형식으로 한 번, 다시 원래 형식으로 한 번 바꾸고 수치를 Markdown 표로 찍는다.
 * 기준값 비교는 하지 않는다 (그건 {@link Regression}). README "지원 범위"의 측정표를 만드는 데 쓴다.
 *
 * <pre>
 * RoundTripReport --docs &lt;문서 폴더&gt; [--out &lt;Markdown 파일&gt;]
 * </pre>
 * 되살린 비율의 분모는 왕복 결과의 문단 수(표 안·각주 문단 포함). 모양 되살리기는 본문 직계 문단만 하므로
 * 표·각주가 많은 문서는 비율이 낮게 나온다.
 */
public final class RoundTripReport {

    // 경고 문구에서 수를 읽음. 문구가 바뀌면 열이 0이 되므로 RoundTripReportTest가 공개 문서로 확인함
    static final Pattern SHAPED = Pattern.compile("글이 그대로인 문단 (\\d+)개의 모양을");
    static final Pattern RESTORED = Pattern.compile("보관한 원본 문단 (\\d+)개를 되살림");

    private RoundTripReport() {
    }

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        Path docs = null;
        Path file = null;
        for (int i = 0; i + 1 < args.length; i += 2) {
            if ("--docs".equals(args[i])) {
                docs = Paths.get(args[i + 1]);
            } else if ("--out".equals(args[i])) {
                file = Paths.get(args[i + 1]);
            } else {
                docs = null;
                break;
            }
        }
        if (docs == null || args.length % 2 != 0) {
            err.println("사용법: RoundTripReport --docs <문서 폴더> [--out <Markdown 파일>]");
            return Regression.USAGE;
        }
        if (!Files.isDirectory(docs)) {
            err.println("문서 폴더가 없습니다: " + docs);
            return Regression.USAGE;
        }
        try {
            List<Line> lines = new ArrayList<Line>();
            for (Path p : Regression.findDocuments(docs)) {
                lines.add(measure(docs, p));
            }
            print(out, lines);
            if (file != null) {
                // Windows 콘솔 코드 페이지와 상관없이 README에 붙일 수 있게 UTF-8 파일로도 씀
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                PrintStream ps = new PrintStream(buf, true, "UTF-8");
                print(ps, lines);
                ps.flush();
                if (file.getParent() != null) {
                    Files.createDirectories(file.getParent());
                }
                Files.write(file, buf.toString("UTF-8").replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
            }
            for (Line l : lines) {
                if (l.error != null) {
                    return Regression.WORSE;
                }
            }
            return Regression.OK;
        } catch (IOException e) {
            err.println("측정 오류: " + e.getMessage());
            return Regression.USAGE;
        }
    }

    /** 문서 하나의 측정값. 실패하면 error에 이유. */
    static final class Line {
        String name;
        boolean hwpx;
        int sourceChars;
        int thereChars;
        int backChars;
        int paragraphs;
        int tables;
        int pictures;
        int skipped;
        int warnings;
        int backParagraphs;
        int backSkipped;
        int backWarnings;
        int shaped;
        int restored;
        String error;
    }

    static Line measure(Path docs, Path file) throws IOException {
        Line l = new Line();
        l.name = docs.relativize(file).toString().replace('\\', '/');
        l.hwpx = l.name.toLowerCase(Locale.ROOT).endsWith(".hwpx");
        byte[] in = Files.readAllBytes(file);
        try {
            l.sourceChars = TextCounter.count(in, l.hwpx);
            ByteArrayOutputStream there = new ByteArrayOutputStream();
            ConvertResult r1 = convert(in, there, l.hwpx);
            l.thereChars = TextCounter.count(there.toByteArray(), !l.hwpx);
            l.paragraphs = r1.getParagraphCount();
            l.tables = r1.getTableCount();
            l.pictures = r1.getPictureCount();
            l.skipped = r1.getSkippedCount();
            l.warnings = r1.getWarnings().size();
            ByteArrayOutputStream back = new ByteArrayOutputStream();
            ConvertResult r2 = convert(there.toByteArray(), back, !l.hwpx);
            l.backChars = TextCounter.count(back.toByteArray(), l.hwpx);
            l.backParagraphs = r2.getParagraphCount();
            l.backSkipped = r2.getSkippedCount();
            l.backWarnings = r2.getWarnings().size();
            l.shaped = sum(SHAPED, r2.getWarnings());
            l.restored = sum(RESTORED, r2.getWarnings());
        } catch (IOException | RuntimeException e) {
            l.error = String.valueOf(e.getMessage());
        }
        return l;
    }

    private static ConvertResult convert(byte[] in, ByteArrayOutputStream out, boolean fromHwpx) throws IOException {
        return fromHwpx
                ? HwpxDocxConverter.hwpxToDocx(new ByteArrayInputStream(in), out, null)
                : HwpxDocxConverter.docxToHwpx(new ByteArrayInputStream(in), out, null);
    }

    static int sum(Pattern p, List<String> warnings) {
        int n = 0;
        for (String w : warnings) {
            Matcher m = p.matcher(w);
            if (m.find()) {
                n += Integer.parseInt(m.group(1));
            }
        }
        return n;
    }

    /** 왕복 문단 중 원본 모양을 되살린 비율. 원본 조각째 되살린 문단도 원본 모양이므로 더함. */
    static String ratio(Line l) {
        if (!l.hwpx) {
            return "-";
        }
        if (l.backParagraphs == 0) {
            return "0%";
        }
        int pct = (int) Math.round(100.0 * Math.min(l.backParagraphs, l.shaped + l.restored) / l.backParagraphs);
        return pct + "%";
    }

    static void print(PrintStream out, List<Line> lines) {
        out.println("| 문서 | 원본 글자 | 변환 글자 | 왕복 글자 | 문단 | 표 | 그림 | 건너뜀 | 경고 | 왕복 건너뜀 | 왕복 경고"
                + " | 모양 되살림 | 원본 조각 되살림 | 되살린 비율 |");
        out.println("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|");
        for (Line l : lines) {
            if (l.error != null) {
                out.println("| " + l.name + " | 실패: " + l.error.replace('|', '/') + " |||||||||||||");
                continue;
            }
            out.println("| " + l.name + " | " + l.sourceChars + " | " + l.thereChars + " | " + l.backChars + " | "
                    + l.paragraphs + " | " + l.tables + " | " + l.pictures + " | " + l.skipped + " | " + l.warnings
                    + " | " + l.backSkipped + " | " + l.backWarnings + " | " + (l.hwpx ? String.valueOf(l.shaped) : "-")
                    + " | " + (l.hwpx ? String.valueOf(l.restored) : "-") + " | " + ratio(l) + " |");
        }
    }
}
