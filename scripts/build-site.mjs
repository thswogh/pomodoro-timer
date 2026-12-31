// site/ 를 docs/ 로 만든다 (GitHub Pages가 docs/ 를 보여 줌).
// 앱 이름은 site/config.json, 버전은 package.json 에서 가져온다.
// 다이얼은 앱에서 쓰는 파일을 그대로 복사한다.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.join(path.dirname(fileURLToPath(import.meta.url)), '..');
const at = (...p) => path.join(root, ...p);
const vars = {
  ...JSON.parse(fs.readFileSync(at('site/config.json'), 'utf8')),
  VERSION: JSON.parse(fs.readFileSync(at('package.json'), 'utf8')).version,
};

fs.rmSync(at('docs'), { recursive: true, force: true });
fs.cpSync(at('site'), at('docs'), { recursive: true });
fs.rmSync(at('docs/config.json'));

const html = fs.readFileSync(at('site/index.html'), 'utf8').replace(/\{\{(\w+)\}\}/g, (_, k) => {
  if (!(k in vars)) throw new Error(`site/config.json 에 ${k} 가 없어요`);
  return vars[k];
});
fs.writeFileSync(at('docs/index.html'), html);
fs.writeFileSync(at('docs/.nojekyll'), '');
for (const f of ['dial.js', 'dial.css']) fs.copyFileSync(at('src/renderer', f), at('docs', f));
fs.copyFileSync(at('assets/icon.png'), at('docs/icon.png'));
console.log(`docs/ 완성: ${vars.NAME} v${vars.VERSION}`);
