// Puts a new version on your phone.  Run: npm run release -- "What changed"
// It raises VERSION, tests, builds, commits, and pushes the app to the `release` branch on
// GitHub. The launcher looks there by itself and installs it while the screen is off.
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { copyFileSync, existsSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from './build.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));
const git = (...args) => execFileSync('git', args, { cwd: here, encoding: 'utf8' }).trim();
const message = process.argv[2];
if (!message) { console.error('Say what changed: npm run release -- "Bigger clock"'); process.exit(1); }
if (git('branch', '--show-current') !== 'main') { console.error('Release from the main branch.'); process.exit(1); }

execFileSync(process.execPath, [join(here, 'test/run.mjs')], { stdio: 'inherit' });

const file = join(here, 'VERSION'), before = readFileSync(file, 'utf8');
// The first release keeps version 1.
const first = !git('ls-remote', 'origin', 'refs/heads/release');
const version = Number(before) + (first ? 0 : 1);
const { apk } = build({ version });
writeFileSync(file, version + '\n');
git('add', '-A');
if (git('status', '--porcelain')) git('commit', '-m', message);
git('push', 'origin', 'main');

// The release branch is checked out separately, in build/dist.
const dist = join(here, 'build/dist');
if (existsSync(dist)) { git('worktree', 'remove', '--force', dist); }
git('worktree', 'prune');
if (first) git('worktree', 'add', '--orphan', '-B', 'release', dist);
else { git('fetch', 'origin', 'release'); git('worktree', 'add', '-B', 'release', dist, 'origin/release'); }
// A few older ones stay, for a phone that read version.json just before this release.
for (const f of readdirSync(dist)) {
  const old = /^launcher-(\d+)\.apk$/.exec(f)?.[1];
  if (old && Number(old) < version - 2) rmSync(join(dist, f));
}
copyFileSync(apk, join(dist, `launcher-${version}.apk`));
copyFileSync(apk, join(dist, 'launcher.apk')); // a fixed address for the first installation
const sha256 = createHash('sha256').update(readFileSync(apk)).digest('hex');
writeFileSync(join(dist, 'version.json'), JSON.stringify({ version, sha256, changes: message }) + '\n');
const inDist = (...args) => execFileSync('git', args, { cwd: dist, encoding: 'utf8' });
inDist('add', '-A');
inDist('commit', '-m', `Version ${version}: ${message}`);
inDist('push', 'origin', 'release');
git('worktree', 'remove', '--force', dist);
console.log(`Version ${version} is online. Your phone finds it within about 15 minutes, or at once with Menu > Check for updates.`);
