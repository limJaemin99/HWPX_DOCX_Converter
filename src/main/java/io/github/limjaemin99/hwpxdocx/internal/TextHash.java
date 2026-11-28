package io.github.limjaemin99.hwpxdocx.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** 원본 문단과 Word 문단을 맞출 때 쓰는 글 해시. 보관 파트에는 글 대신 이 값만 둠. */
public final class TextHash {

    /** 표처럼 글로 맞추지 않는 블록. 해시(16진수)와 겹치지 않음. */
    public static final String TABLE = "tbl";

    private TextHash() {
    }

    /** SHA-256 앞 8바이트(16진수 16자). */
    public static String of(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                b.append(Character.forDigit((d[i] >> 4) & 0xF, 16)).append(Character.forDigit(d[i] & 0xF, 16));
            }
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            // 모든 Java 구현에 SHA-256이 있어야 함 (MessageDigest 명세)
            throw new IllegalStateException(e);
        }
    }
}
