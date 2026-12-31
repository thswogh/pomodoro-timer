// 새 컴퓨터에서 한 번 실행: node scripts/setup.mjs
// 필요한 프로그램을 확인하고, npm 패키지와 android/local.properties 를 준비한다.
// 비밀번호나 서명 키는 만들거나 출력하지 않는다.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const at = (...p) => path.join(root, ...p);
const home = os.homedir();
const ok = (m) => console.log(`✅ ${m}`);
const todo = (m) => console.log(`⚠️  ${m}`);
const firstDir = (list) => list.find((p) => p && fs.existsSync(p));

const major = Number(process.versions.node.split('.')[0]);
if (major < 20) {
  console.error(`Node.js ${process.versions.node} 은 오래됐어요. https://nodejs.org 에서 LTS를 설치하고 다시 실행하세요.`);
  process.exit(1);
}
ok(`Node.js ${process.versions.node}`);

console.log('\n패키지를 설치해요 (몇 분 걸릴 수 있어요)');
execSync('npm ci', { cwd: root, stdio: 'inherit' });
ok('데스크톱 앱 준비 끝: npm start');

console.log('\n안드로이드 (폰 앱을 고칠 때만 필요해요)');
const sdk = firstDir([
  process.env.ANDROID_HOME,
  process.env.LOCALAPPDATA && path.join(process.env.LOCALAPPDATA, 'Android/Sdk'),
  path.join(home, 'Library/Android/sdk'),
  path.join(home, 'Android/Sdk'),
]);
const jdk = firstDir([
  process.env.JAVA_HOME,
  'C:/Program Files/Android/Android Studio/jbr',
  '/Applications/Android Studio.app/Contents/jbr/Contents/Home',
]);
const props = at('android/local.properties');

if (!sdk || !jdk) {
  todo('Android Studio가 없어요. 설치하고 한 번 실행한 뒤 이 명령을 다시 실행하세요.');
} else {
  ok(`Android SDK: ${sdk}`);
  ok(`Java: ${jdk}`);
  const text = fs.existsSync(props) ? fs.readFileSync(props, 'utf8') : '';
  const line = `sdk.dir=${sdk.replace(/\\/g, '/')}`;
  const cur = text.match(/^sdk\.dir=(.*)$/m);
  const curDir = cur && cur[1].trim().replace(/\\:/g, ':').replace(/\\\\/g, '/');
  if (!cur) fs.writeFileSync(props, `${line}\n${text}`);
  else if (!fs.existsSync(curDir)) fs.writeFileSync(props, text.replace(cur[0], () => line));
  ok('android/local.properties 의 SDK 위치 확인');
}

const saved = fs.existsSync(props) ? fs.readFileSync(props, 'utf8') : '';
const key = saved.match(/^POMO_STORE_FILE=(.*)$/m);
// 상대 경로는 Gradle과 똑같이 android/app 기준으로 본다.
const keyFile = key && path.resolve(at('android/app'), key[1].trim().replace(/\\:/g, ':').replace(/\\\\/g, '/'));
if (!keyFile) todo('서명 키 설정이 없어요. 테스트 빌드는 되지만 배포용 APK는 못 만들어요. (DEVELOPMENT.md 참고)');
else if (!fs.existsSync(keyFile)) todo('서명 키 파일을 못 찾았어요. local.properties 의 POMO_STORE_FILE 을 새 위치로 고치세요.');
else ok('배포용 서명 키 확인');
