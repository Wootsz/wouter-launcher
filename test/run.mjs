// Tests that need no phone.  Run: npm test
import { execFileSync } from 'node:child_process';
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { findJava } from '../build.mjs';

const here = fileURLToPath(new URL('..', import.meta.url)), out = join(here, 'build/tests');
mkdirSync(out, { recursive: true });
const java = join(findJava(), 'bin');
execFileSync(join(java, 'javac'), ['-encoding', 'UTF-8', '-d', out, join(here, 'src/nl/wouterbrozius/launcher/TodoText.java'), join(here, 'test/TodoTextTest.java')], { stdio: 'inherit' });
execFileSync(join(java, 'java'), ['-cp', out, 'nl.wouterbrozius.launcher.TodoTextTest'], { stdio: 'inherit' });
