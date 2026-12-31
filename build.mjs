// Builds the launcher: build/launcher.apk.  Run: npm run build
// Needs, besides Node:
//   ANDROID_HOME  an Android SDK with platforms/android-36 and build-tools/36.0.0 (default: ~/Android/Sdk)
//   JAVA_HOME     a JDK, version 17 or newer (default: the one inside IntelliJ)
// The first build makes signing.p12. Keep a copy of that file somewhere safe and never
// publish it: Android only accepts an update that is signed with the same key.
//
// npm run build -- --test makes build/test/launcher.apk, which talks to servers on this
// computer (see test/) instead of the real ones. Never release that one.
import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = fileURLToPath(new URL('.', import.meta.url));
const exe = process.platform === 'win32' ? '.exe' : '';

export function findJava() {
  const jetbrains = 'C:/Program Files/JetBrains';
  const places = [process.env.JAVA_HOME, ...(existsSync(jetbrains) ? readdirSync(jetbrains).map(d => join(jetbrains, d, 'jbr')) : [])];
  const found = places.find(p => p && existsSync(join(p, 'bin', 'javac' + exe))); // a JRE has no javac
  if (!found) throw new Error('No JDK found. Set JAVA_HOME; see the top of build.mjs.');
  return found;
}

export function build({ test = false, version = Number(readFileSync(join(here, 'VERSION'), 'utf8')) } = {}) {
  const sdk = process.env.ANDROID_HOME || join(homedir(), 'Android/Sdk');
  const tools = join(sdk, 'build-tools/36.0.0'), platform = join(sdk, 'platforms/android-36/android.jar');
  if (!existsSync(platform)) throw new Error('No Android SDK found. Set ANDROID_HOME; see the top of build.mjs.');
  const javaHome = findJava();
  const out = join(here, test ? 'build/test' : 'build/release');
  const run = (program, ...args) => execFileSync(program, args, { cwd: out, stdio: 'inherit' });
  const tool = (name, ...args) => run(join(tools, name + exe), ...args);
  const java = (name, ...args) => run(join(javaHome, 'bin', name + exe), ...args);
  const filesIn = (dir, end) => readdirSync(dir, { recursive: true }).filter(f => f.endsWith(end)).map(f => join(dir, f));

  rmSync(out, { recursive: true, force: true });
  mkdirSync(join(out, 'classes'), { recursive: true });
  mkdirSync(join(out, 'gen'), { recursive: true });

  const pc = 'http://10.0.2.2:8799'; // this computer, seen from the emulator
  writeFileSync(join(out, 'gen/Config.java'), `package nl.wouterbrozius.launcher;
final class Config {
    static final String UPDATES = "${test ? pc + '/updates/' : 'https://raw.githubusercontent.com/Wootsz/wouter-launcher/release/'}";
    static final String NOTES = "${test ? pc + '/notes/' : 'https://www.wouterbrozius.nl/notes/'}";
    static final String CLAUDE = "${test ? pc + '/v1/messages' : 'https://api.anthropic.com/v1/messages'}";
    private Config() {}
}
`);
  let manifest = readFileSync(join(here, 'AndroidManifest.xml'), 'utf8');
  if (test) manifest = manifest.replace('usesCleartextTraffic="false"', 'usesCleartextTraffic="true"');
  writeFileSync(join(out, 'AndroidManifest.xml'), manifest);

  tool('aapt2', 'compile', '--dir', join(here, 'res'), '-o', 'res.zip');
  tool('aapt2', 'link', 'res.zip', '-o', 'app.apk', '-I', platform, '--manifest', 'AndroidManifest.xml', '--java', 'gen',
    '--min-sdk-version', '31', '--target-sdk-version', '36', '--version-code', String(version), '--version-name', String(version));
  java('javac', '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-Xlint:-options', '-classpath', platform, '-d', 'classes',
    ...filesIn(join(here, 'src'), '.java'), ...filesIn(join(out, 'gen'), '.java'));
  java('java', '-cp', join(tools, 'lib/d8.jar'), 'com.android.tools.r8.D8', '--release', '--min-api', '31', '--lib', platform, '--output', '.',
    ...filesIn(join(out, 'classes'), '.class'));
  tool('aapt', 'add', 'app.apk', 'classes.dex');
  tool('zipalign', '-f', '4', 'app.apk', 'aligned.apk');

  const key = join(here, 'signing.p12'), password = 'pass:wouter-launcher'; // the file itself is what to keep private
  if (!existsSync(key)) {
    java('keytool', '-genkeypair', '-keystore', key, '-storetype', 'PKCS12', '-storepass', password.slice(5), '-alias', 'launcher',
      '-keyalg', 'RSA', '-keysize', '3072', '-validity', '20000', '-dname', 'CN=Launcher');
  }
  java('java', '-jar', join(tools, 'lib/apksigner.jar'), 'sign', '--ks', key, '--ks-pass', password, '--v4-signing-enabled', 'false',
    '--out', 'launcher.apk', 'aligned.apk');
  const apk = join(out, 'launcher.apk');
  console.log(`Made version ${version}: ${apk}`);
  return { apk, version };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) build({ test: process.argv.includes('--test') });
