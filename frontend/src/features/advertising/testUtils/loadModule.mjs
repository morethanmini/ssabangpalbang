import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import * as ts from 'typescript';

const urls = new Map();
export async function moduleUrl(name) {
  if (urls.has(name)) return urls.get(name);
  const source = await readFile(new URL(`../${name}.ts`, import.meta.url), 'utf8');
  let { outputText } = ts.transpileModule(source, {
    compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 },
  });
  const imports = [...outputText.matchAll(/from ['"]\.\/(\w+)['"]/g)];
  for (const [, dependency] of imports) {
    const url = await moduleUrl(dependency);
    outputText = outputText
      .replaceAll(`'./${dependency}'`, `'${url}'`)
      .replaceAll(`"./${dependency}"`, `"${url}"`);
  }
  const url = `data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`;
  urls.set(name, url);
  return url;
}
export async function loadModule(name) {
  return import(await moduleUrl(name));
}
