// Builds the launcher: build/launcher.apk.  Run: npm run build
// Needs, besides Node:
//   ANDROID_HOME  an Android SDK with platforms/android-36 and build-tools/36.0.0 (default: ~/Android/Sdk)
//   JAVA_HOME     a JDK, version 17 or newer (default: the one inside IntelliJ)
// The first build makes signing.p12. Keep a copy of that file somewhere safe and never
// publish it: Android only accepts an update that is signed with the same key.
//
// npm run build -- --test makes build/test/launcher.apk, which talks to servers on this
// computer (see test/) instead of the real ones. Never release that one.
//
// npm run build -- --play makes build/play/launcher.aab for Google Play, which does the updating
// itself: that version can't install anything. It needs bundletool.jar from
// https://github.com/google/bundletool/releases in BUNDLETOOL (default: ~/Android/bundletool).
// It also makes build/play/launcher.apk, the same app for trying out on a phone.
import { execFileSync } from 'node:child_process';
import { copyFileSync, existsSync, mkdirSync, readdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { crc32 } from 'node:zlib';

const here = fileURLToPath(new URL('.', import.meta.url));
const exe = process.platform === 'win32' ? '.exe' : '';

export function findJava() {
  const jetbrains = 'C:/Program Files/JetBrains';
  const places = [process.env.JAVA_HOME, ...(existsSync(jetbrains) ? readdirSync(jetbrains).map(d => join(jetbrains, d, 'jbr')) : [])];
  const found = places.find(p => p && existsSync(join(p, 'bin', 'javac' + exe))); // a JRE has no javac
  if (!found) throw new Error('No JDK found. Set JAVA_HOME; see the top of build.mjs.');
  return found;
}

/** A zip file with everything in a folder, not compressed. */
function zip(dir) {
  const parts = [], index = [];
  let at = 0;
  for (const entry of readdirSync(dir, { recursive: true, withFileTypes: true })) {
    if (!entry.isFile()) continue;
    const path = join(entry.parentPath, entry.name), data = readFileSync(path);
    const name = Buffer.from(relative(dir, path).replaceAll('\\', '/'));
    const about = Buffer.alloc(26); // from "version needed" up to the name
    about.writeUInt16LE(20, 0);
    about.writeUInt16LE(0x21, 8); // the first date a zip can hold, 1 January 1980
    about.writeUInt32LE(crc32(data), 10);
    about.writeUInt32LE(data.length, 14);
    about.writeUInt32LE(data.length, 18);
    about.writeUInt16LE(name.length, 22);
    const where = Buffer.alloc(14);
    where.writeUInt32LE(at, 10);
    index.push(Buffer.from([0x50, 0x4b, 1, 2, 20, 0]), about, where, name);
    parts.push(Buffer.from([0x50, 0x4b, 3, 4]), about, name, data);
    at += 30 + name.length + data.length;
  }
  const list = Buffer.concat(index), end = Buffer.alloc(22), count = index.length / 4;
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(count, 8);
  end.writeUInt16LE(count, 10);
  end.writeUInt32LE(list.length, 12);
  end.writeUInt32LE(at, 16);
  return Buffer.concat([...parts, list, end]);
}

export function build({ test = false, play = false, version = Number(readFileSync(join(here, 'VERSION'), 'utf8')) } = {}) {
  const sdk = process.env.ANDROID_HOME || join(homedir(), 'Android/Sdk');
  const tools = join(sdk, 'build-tools/36.0.0'), platform = join(sdk, 'platforms/android-36/android.jar');
  if (!existsSync(platform)) throw new Error('No Android SDK found. Set ANDROID_HOME; see the top of build.mjs.');
  const javaHome = findJava();
  const out = join(here, play ? 'build/play' : test ? 'build/test' : 'build/release');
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
    static final String SITE = "${test ? pc + '/site/' : 'https://claude.ai/'}";
    private Config() {}
}
`);
  let manifest = readFileSync(join(here, 'AndroidManifest.xml'), 'utf8');
  if (play) {
    manifest = manifest.replace(/\s*<!-- Updates -->[^]*?<!-- End of updates -->/g, '');
    if (/INSTALL_PACKAGES|WITHOUT_USER_ACTION|InstallResult/.test(manifest)) throw new Error('The version for Google Play must not install updates.');
  }
  if (test) manifest = manifest.replace('usesCleartextTraffic="false"', 'usesCleartextTraffic="true"');
  writeFileSync(join(out, 'AndroidManifest.xml'), manifest);

  tool('aapt2', 'compile', '--dir', join(here, 'res'), '-o', 'res.zip');
  const link = (file, ...more) => tool('aapt2', 'link', 'res.zip', '-o', file, '-I', platform, '--manifest', 'AndroidManifest.xml', ...more,
    '--min-sdk-version', '31', '--target-sdk-version', '36', '--version-code', String(version), '--version-name', String(version));
  link('app.apk', '--java', 'gen');
  java('javac', '-encoding', 'UTF-8', '-source', '17', '-target', '17', '-Xlint:-options', '-classpath', platform, '-d', 'classes',
    ...filesIn(join(here, 'src'), '.java'), ...filesIn(join(here, 'updates', play ? 'play' : 'github'), '.java'), ...filesIn(join(out, 'gen'), '.java'));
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
  if (!play) return { apk, version };

  // An app bundle: the same parts, laid out in the way Google Play wants them.
  const bundletool = process.env.BUNDLETOOL || join(homedir(), 'Android/bundletool/bundletool.jar');
  if (!existsSync(bundletool)) throw new Error('No bundletool found. Set BUNDLETOOL; see the top of build.mjs.');
  const base = join(out, 'base');
  // On Windows, aapt2 doesn't make the folders itself.
  for (const dir of readdirSync(join(here, 'res'))) if (!dir.startsWith('values')) mkdirSync(join(base, 'res', dir), { recursive: true });
  link('base', '--proto-format', '--output-to-dir');
  mkdirSync(join(base, 'manifest'));
  mkdirSync(join(base, 'dex'));
  renameSync(join(base, 'AndroidManifest.xml'), join(base, 'manifest/AndroidManifest.xml'));
  copyFileSync(join(out, 'classes.dex'), join(base, 'dex/classes.dex'));
  writeFileSync(join(out, 'base.zip'), zip(base));
  java('java', '-jar', bundletool, 'build-bundle', '--modules=base.zip', '--output=launcher.aab');
  // Only the old kind of signature: that is the one a bundle has.
  java('java', '-jar', join(tools, 'lib/apksigner.jar'), 'sign', '--ks', key, '--ks-pass', password, '--min-sdk-version', '23',
    '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'false', '--v3-signing-enabled', 'false', '--v4-signing-enabled', 'false', 'launcher.aab');
  java('java', '-jar', bundletool, 'validate', '--bundle=launcher.aab');
  const aab = join(out, 'launcher.aab');
  console.log(`For Google Play: ${aab}`);
  return { apk, aab, version };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) build({ test: process.argv.includes('--test'), play: process.argv.includes('--play') });
