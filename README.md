# 뽀모도로 타이머

실물 아날로그 타이머처럼 생긴 데스크톱 뽀모도로 타이머입니다. (Windows / macOS Apple Silicon)

- 60분 다이얼: 드래그해서 시간을 맞추고, 가운데 손잡이를 눌러 시작/일시정지
- 집중 · 짧은 휴식 · 긴 휴식 모드, 시간 설정 변경
- 세션 종료 알림음 + 시스템 알림
- 할 일 목록과 작업별 뽀모도로 기록, 오늘 완료 개수
- 항상 위에 표시, 트레이(메뉴 막대) 아이콘
- 타이머가 도는 동안 창을 최소화하거나 닫으면 화면 오른쪽 아래에 작은 타이머 위젯 표시

## 설치 파일 받기

- **macOS (Apple Silicon)**: 저장소의 [Releases](../../releases) 또는 Actions 탭의 `Pomodoro-mac-arm64` 아티팩트에서 `.dmg` 다운로드
- **Windows**: `npm run dist` 로 직접 빌드 (`dist/Pomodoro-Setup-*.exe`)

### 맥에서 처음 열기

Apple 개발자 인증서로 서명하지 않은 앱이라 처음 열 때 경고가 뜹니다.

1. `.dmg`를 열고 **Pomodoro**를 **Applications** 폴더로 드래그
2. 앱을 실행하면 경고가 뜹니다 → **시스템 설정 → 개인정보 보호 및 보안**으로 가서 아래쪽의 **그래도 열기**를 클릭
3. 그래도 "손상되었기 때문에 열 수 없습니다"라고 나오면 터미널에서 아래 명령을 한 번 실행합니다.

   ```sh
   xattr -cr /Applications/Pomodoro.app
   ```

## 개발

```sh
npm install
npm start          # 실행
npm run dist       # Windows 설치 파일 (Windows에서)
npm run dist:mac   # macOS arm64 DMG (macOS에서)
```
