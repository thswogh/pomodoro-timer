# 다른 컴퓨터에서 이어서 작업하기

## 1. 설치할 것

| 프로그램 | 언제 필요한가 |
|---|---|
| [Git](https://git-scm.com/) | 항상 |
| [Node.js](https://nodejs.org/) LTS | 항상 |
| [Android Studio](https://developer.android.com/studio) | 폰 앱을 고칠 때만 |

Windows용 설치 파일은 Windows에서, macOS용 DMG는 Mac이나 GitHub Actions에서 만들어요.

## 2. 받아서 준비하기

경로에 한글이 없는 폴더에서 실행하세요. (안드로이드 빌드가 한글 경로에서 실패할 수 있어요)

```sh
git clone https://github.com/thswogh/pomodoro-timer.git
cd pomodoro-timer
node scripts/setup.mjs
```

작업 중인 브랜치가 있으면 `node scripts/setup.mjs` 전에 `git switch 브랜치이름` 으로 옮기세요.

## 3. 자주 쓰는 명령

| 할 일 | 명령 |
|---|---|
| 데스크톱 앱 실행 | `npm start` |
| Windows 설치 파일 만들기 | `npm run dist` |
| 다운로드 페이지 만들기 (`site/` → `docs/`) | `node scripts/build-site.mjs` |
| 폰 앱 테스트 빌드 | `android` 폴더에서 `./gradlew assembleDebug` |
| 폰 앱 배포 빌드 | `android` 폴더에서 `./gradlew assembleRelease` |

`gradlew` 가 Java를 못 찾으면 `JAVA_HOME` 을 Android Studio 안의 `jbr` 폴더로 지정하세요.

- Windows PowerShell: `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"`
- macOS: `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`

`docs/` 는 자동으로 만들어지니 직접 고치지 말고 `site/` 를 고치세요.

## 4. 안드로이드 서명 키 (저장소에 없음)

배포용 APK는 늘 같은 키로 서명해야 해요. 키가 다르면 이미 설치한 사람이 업데이트할 수 없어요.
키 파일(`.jks`)과 비밀번호는 저장소에 올리지 말고 USB나 비밀번호 관리자로 옮기세요.

새 컴퓨터의 `android/local.properties` 에 아래 네 줄을 넣어요. 경로에는 `/` 를 쓰세요. (상대 경로는 `android/app` 기준이에요)

```properties
POMO_STORE_FILE=C:/keys/파일이름.jks
POMO_STORE_PASSWORD=
POMO_KEY_ALIAS=
POMO_KEY_PASSWORD=
```

키가 없어도 데스크톱 앱과 폰 앱 테스트 빌드는 할 수 있어요. 테스트 빌드는 서명이 달라서, 정식 앱이 깔린 폰에는 덮어 설치되지 않아요.

## 5. 두 컴퓨터를 오갈 때

자리를 옮기기 전에 커밋하고 `git push`, 새 자리에서는 시작할 때 `git pull` 하세요.
