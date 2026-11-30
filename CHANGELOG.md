# 변경 기록

이 파일은 [Keep a Changelog](https://keepachangelog.com/ko/1.1.0/) 형식을 따르고, 버전은 [유의적 버전](https://semver.org/lang/ko/)을 따릅니다.

## [Unreleased]

## [0.5.0] - 2026-11-29

첫 공개판. **Word에서 직접 확인하지 않은 1.0 전 공개판입니다.** DOCX 결과는 DOCX 규격 검사(Open XML SDK)와 LibreOffice로 확인했고, HWPX 결과는 한컴오피스 한글로 확인합니다. Word에서 직접 보는 확인은 v1.0.0 전에 합니다.

### 추가
- 공개 API: `HwpxDocxConverter.hwpxToDocx`·`docxToHwpx` (스트림 입출력, 정적 상태 없음), `ConvertOptions`, `ConvertResult` (옮긴 문단·표·그림 수, 건너뛴 요소, 경고), `ConvertException`
- 명령줄 도구: `java -jar hwpx-docx-converter-<버전>.jar 입력 출력` (확장자로 방향을 정함)
- HWPX → DOCX
  - 글자·문단 모양, 표(셀 합치기·테두리·배경), 그림, 쪽 설정·머리말·꼬리말·쪽 번호, 머리말·꼬리말 안 그림
  - 여러 구역. 구역 중간에 바뀌는 단 설정과 머리말·꼬리말은 Word 구역 나누기로
  - 문단 번호·글머리표 (한자 숫자 번호 모양 포함), 각주·미주, 책갈피, 링크
- DOCX → HWPX
  - 글자·문단 모양, 표, 그림 (VML 그림 워터마크 포함), 쪽 설정·머리말·꼬리말·쪽 번호
  - 여러 구역. Word '이어서' 구역 나누기는 같은 구역 안 단 바꿈으로
  - 자동 번호·글머리표, 각주·미주, 책갈피, 외부 주소 링크 (한컴 HYPERLINK 필드)
- 그림 흐리게 효과: Word '희미하게' ↔ 한글 '워터마크 효과'
- 글꼴 줄 높이 표(jar 안 자원)로 DOCX → HWPX 줄 간격 보정. Word 30줄 평균 실측값 기준이고, 실측이 없는 글꼴은 TTF 계산값. 값마다 출처를 표시
- 원본 보관 (HWPX → DOCX → HWPX 왕복)
  - 건너뛴 요소가 든 문단의 원본을 DOCX 사용자 정의 XML 파트에 보관하고 숨은 책갈피로 되살림. 원본 모양 정의와 그림 데이터도 함께 보관
  - 번호가 걸린 문단은 원본 조각을 되살리되 문단 모양은 변환 결과를 써서 번호가 앞뒤와 이어지게 함
  - 글이 그대로인 문단은 보관한 원본 문단·글자 모양으로 되살림 (글 해시를 최장 공통 부분열로 맞춤)
- 코드로 만드는 빈 HWPX·DOCX 골격
- 시험: JUnit 없는 시험 실행기, 회귀 시험 실행기(글자 수·요소 수 기준값), 왕복 측정표(`build.ps1 roundtrip`), 여러 스레드 동시 변환 시험
- 공개 시험 문서: 한컴오피스 한글로 만든 HWPX 9개, LibreOffice로 만든 DOCX 7개 (DOCX를 만드는 수동 워크플로 포함)
- CI: JDK 17 빌드, JDK 8·17·21 시험, 네트워크 접근 코드 검사, DOCX 규격 검사(Open XML SDK), LibreOffice로 DOCX → PDF 변환(쪽수는 참고값), CodeQL, Dependabot, main에 합칠 때 자동 릴리스(jar + SHA-256)
- README: 폐쇄망 사용, 지원 범위, 알려진 한계, 경고 읽는 법, 측정. 이슈·PR 양식

### 보안
- XML을 읽고 쓸 때 외부 참조를 끔 (DOCTYPE 거부, 외부 엔티티·DTD 끔). 다른 XML 구현이 잡혀 설정이 먹지 않으면 오류로 알림
- 실행 중 네트워크에 접근하지 않음 (CI에서 검사)
- 비정상적으로 큰 표 크기에서 메모리 부족 대신 `ConvertException`

### 수정
- 큰 DOCX 변환 때 DOM 지연 노드 확장을 꺼 메모리를 줄임
- HWPX → DOCX 글자 크기가 DOCX 규격 범위를 넘지 않게 함
- 쪽 설정이 같은 구역 나누기에서 머리말만 바뀌면 DOCX → HWPX 때 같은 구역 안 머리말 컨트롤로 둠
