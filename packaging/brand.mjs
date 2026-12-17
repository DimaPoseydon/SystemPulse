// Optional Linux cross-build. The Windows build uses jpackage --icon.
import { NtExecutable, NtExecutableResource, Resource, Data } from 'resedit';
import fs from 'node:fs';
import assert from 'node:assert/strict';

const exe = NtExecutable.from(fs.readFileSync(process.argv[2]));
const resources = NtExecutableResource.from(exe);
const icon = Data.IconFile.from(fs.readFileSync(process.argv[3]));
Resource.IconGroupEntry.replaceIconsForResource(resources.entries, 1, 1033, icon.icons.map(i => i.data));
resources.outputResource(exe);
const bytes = Buffer.from(exe.generate());
const check = NtExecutableResource.from(NtExecutable.from(bytes));
const group = Resource.IconGroupEntry.fromEntries(check.entries)[0];
assert.deepEqual(group.icons.map(item => item.width || 256), [16,20,24,32,40,48,64,128,256]);
assert.equal(group.getIconItemsFromEntries(check.entries).length, 9);
fs.writeFileSync(process.argv[4], bytes);
