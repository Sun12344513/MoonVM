#!/usr/bin/env node
/**
 * MoonVM Local Automation Server (Zero External Dependencies)
 * Runs natively inside Android Termux (rootless) or Linux servers.
 * Binds strictly to 127.0.0.1 by default and enforces Bearer API token authentication.
 */

import http from 'node:http';
import https from 'node:https';
import net from 'node:net';
import fs from 'node:fs';
import path from 'node:path';
import os from 'node:os';
import crypto from 'node:crypto';
import { spawn, spawnSync, execFileSync } from 'node:child_process';

const BIND_HOST = process.env.MOONVM_HOST || '127.0.0.1';
const BIND_PORT = Number(process.env.MOONVM_PORT || 7788);
const ROOT_DIR = process.env.MOONVM_ROOT || path.join(os.homedir(), 'MoonVM');
const DIRS = {
  root: ROOT_DIR,
  disks: path.join(ROOT_DIR, 'VirtualDisks'),
  debian12: path.join(ROOT_DIR, 'VirtualDisks', 'Debian12'),
  isos: path.join(ROOT_DIR, 'ISOs'),
  shared: path.join(ROOT_DIR, 'Shared'),
  deploys: path.join(ROOT_DIR, 'Deploys'),
  snapshots: path.join(ROOT_DIR, 'Snapshots'),
  logs: path.join(ROOT_DIR, 'logs'),
  config: path.join(ROOT_DIR, 'config'),
  tmp: path.join(ROOT_DIR, 'tmp'),
};
const STATE_FILE = path.join(DIRS.config, 'state.json');
const TOKEN_FILE = path.join(DIRS.config, 'server.token');
const SERVER_LOG = path.join(DIRS.logs, 'automation-server.log');
const ALLOWED_ISO_HOSTS = new Set([
  'cdimage.debian.org',
  'deb.debian.org',
  'cloud.debian.org',
  'releases.ubuntu.com',
  'cdimage.ubuntu.com',
  'cloud-images.ubuntu.com',
  'dl-cdn.alpinelinux.org',
  'download.fedoraproject.org',
  'geo.mirror.pkgbuild.com',
  'cdimage.kali.org',
  'download.cirros-cloud.net',
]);

for (const dir of Object.values(DIRS)) {
  fs.mkdirSync(dir, { recursive: true });
}

function loadOrCreateToken() {
  if (fs.existsSync(TOKEN_FILE)) {
    const existing = fs.readFileSync(TOKEN_FILE, 'utf8').trim();
    if (existing.length >= 24) return existing;
  }
  const token = crypto.randomBytes(24).toString('hex');
  fs.writeFileSync(TOKEN_FILE, token + '\n', { mode: 0o600 });
  return token;
}

const API_TOKEN = process.env.MOONVM_TOKEN || loadOrCreateToken();

const wsClients = new Set();
const activeDownloads = new Map();
const runningChildren = new Map();
const runningDeploys = new Map();

let state = loadState();

function defaultState() {
  return {
    version: 3,
    vms: [],
    isos: [],
    deploys: [],
    tasks: [],
    activities: [],
  };
}

function loadState() {
  try {
    if (fs.existsSync(STATE_FILE)) {
      const parsed = JSON.parse(fs.readFileSync(STATE_FILE, 'utf8'));
      return { ...defaultState(), ...parsed };
    }
  } catch (err) {
    appendLog('ERROR', `Failed to read state.json: ${err.message}`);
  }
  return defaultState();
}

function saveState() {
  try {
    const tmpPath = STATE_FILE + '.tmp';
    fs.writeFileSync(tmpPath, JSON.stringify(state, null, 2), { mode: 0o600 });
    fs.renameSync(tmpPath, STATE_FILE);
  } catch (err) {
    appendLog('ERROR', `Failed to save state.json: ${err.message}`);
  }
}

function nowIso() {
  return new Date().toISOString();
}

function appendLog(level, message, vmId = null) {
  const line = `${nowIso()} [${level}]${vmId ? ` [${vmId}]` : ''} ${message}`;
  console.log(line);
  try {
    fs.appendFileSync(SERVER_LOG, line + '\n');
  } catch { /* ignore log write errors */ }
  state.activities = [{ ts: nowIso(), level, message, vmId }, ...(state.activities || [])].slice(0, 100);
  broadcast({ type: 'log', level, message, vmId, ts: nowIso() });
}

function safeId(raw, fallback = 'item') {
  return String(raw || '').replace(/[^a-zA-Z0-9._-]/g, '_').slice(0, 48) || fallback;
}

function isInsideRoot(targetPath) {
  const resolved = path.resolve(targetPath);
  const rootResolved = path.resolve(ROOT_DIR);
  return resolved === rootResolved || resolved.startsWith(rootResolved + path.sep);
}

function resolveUserPath(rawPath) {
  let clean = String(rawPath || '').trim() || DIRS.shared;
  if (clean === '~') clean = os.homedir();
  else if (clean.startsWith('~/')) clean = path.join(os.homedir(), clean.slice(2));
  const resolved = path.resolve(clean);
  const homeResolved = path.resolve(os.homedir());
  const rootResolved = path.resolve(ROOT_DIR);
  const ok =
    resolved === homeResolved ||
    resolved.startsWith(homeResolved + path.sep) ||
    resolved === rootResolved ||
    resolved.startsWith(rootResolved + path.sep);
  if (!ok) throw new Error('Path must stay inside your Termux home (~) or ~/MoonVM directory.');
  return resolved;
}

function fetchMirrorDirectory(dirUrl, redirectsLeft = 4) {
  return new Promise((resolve, reject) => {
    let parsed;
    try {
      parsed = new URL(dirUrl);
    } catch {
      return reject(new Error('Invalid mirror URL'));
    }
    if (parsed.protocol !== 'https:') {
      return reject(new Error('Only HTTPS mirror directories are allowed.'));
    }
    const req = https.get(parsed, { headers: { 'User-Agent': 'MoonVM/2.0' }, timeout: 12000 }, (res) => {
      if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location && redirectsLeft > 0) {
        res.resume();
        const nextUrl = new URL(res.headers.location, parsed).toString();
        return resolve(fetchMirrorDirectory(nextUrl, redirectsLeft - 1));
      }
      if (res.statusCode !== 200) {
        res.resume();
        return reject(new Error(`Mirror returned HTTP ${res.statusCode}`));
      }
      let html = '';
      res.on('data', (c) => {
        if (html.length < 512000) html += c.toString('utf8');
      });
      res.on('end', () => {
        const entries = [];
        const seen = new Set();
        const re = /href="([^"?#]+)"/gi;
        let m;
        while ((m = re.exec(html)) !== null) {
          const href = m[1];
          if (href.startsWith('../') || href === '/' || href.startsWith('http://')) continue;
          const isDir = href.endsWith('/');
          const isImage = /\.(img|qcow2|iso|raw|xz|gz)$/i.test(href);
          if (!isDir && !isImage) continue;
          let fullUrl;
          try {
            fullUrl = new URL(href, parsed).toString();
          } catch { continue; }
          if (seen.has(fullUrl)) continue;
          seen.add(fullUrl);
          entries.push({
            name: decodeURIComponent(href.replace(/\/$/, '')),
            url: fullUrl,
            isDir,
          });
        }
        resolve({ url: parsed.toString(), entries: entries.slice(0, 120) });
      });
    });
    req.on('error', reject);
    req.on('timeout', () => {
      req.destroy(new Error('Mirror request timed out'));
    });
  });
}

function whichBinary(name) {
  const localBin = path.join(ROOT_DIR, 'bin', name);
  try {
    fs.accessSync(localBin, fs.constants.X_OK);
    return localBin;
  } catch { /* continue */ }
  const pathEnv = process.env.PATH || '';
  for (const dir of pathEnv.split(path.delimiter)) {
    const full = path.join(dir, name);
    try {
      fs.accessSync(full, fs.constants.X_OK);
      return full;
    } catch { /* continue */ }
  }
  return null;
}

function runCommandQuick(bin, args = []) {
  try {
    return execFileSync(bin, args, { encoding: 'utf8', timeout: 5000, stdio: ['ignore', 'pipe', 'ignore'] }).trim();
  } catch {
    return '';
  }
}

function isPidAlive(pid) {
  const num = Number(pid);
  if (!Number.isInteger(num) || num <= 1) return false;
  try {
    process.kill(num, 0);
    return true;
  } catch {
    return false;
  }
}

function syncVmLiveStates() {
  let changed = false;
  for (const vm of state.vms) {
    const alive = vm.pid ? isPidAlive(vm.pid) : false;
    if (vm.status === 'RUNNING' && !alive) {
      vm.status = 'STOPPED';
      vm.pid = null;
      vm.startedAt = null;
      changed = true;
    } else if (alive && vm.status === 'STOPPED') {
      vm.status = 'RUNNING';
      changed = true;
    }
  }
  if (changed) saveState();
}

function collectSystemInfo() {
  syncVmLiveStates();
  const isTermux = Boolean(process.env.TERMUX_VERSION) || fs.existsSync('/data/data/com.termux/files/usr');
  const qemuArm = whichBinary('qemu-system-aarch64');
  const qemuX86 = whichBinary('qemu-system-x86_64');
  const qemuImg = whichBinary('qemu-img');
  const activeQemu = qemuArm || qemuX86;
  const qemuVersion = activeQemu ? runCommandQuick(activeQemu, ['--version']).split('\n')[0] || null : null;
  const qemuArm64Version = qemuArm ? runCommandQuick(qemuArm, ['--version']).split('\n')[0] || null : null;
  const qemuX86Version = qemuX86 ? runCommandQuick(qemuX86, ['--version']).split('\n')[0] || null : null;
  const qemuArm64Machines = qemuArm
    ? runCommandQuick(qemuArm, ['-machine', 'help']).split('\n').slice(1).map((s) => s.trim().split(/\s+/)[0]).filter(Boolean).slice(0, 20)
    : [];
  const qemuX86Machines = qemuX86
    ? runCommandQuick(qemuX86, ['-machine', 'help']).split('\n').slice(1).map((s) => s.trim().split(/\s+/)[0]).filter(Boolean).slice(0, 20)
    : [];
  const qemuDisplays = activeQemu
    ? runCommandQuick(activeQemu, ['-display', 'help']).split('\n').slice(1).map((s) => s.trim()).filter(Boolean)
    : [];
  const cloudInitIsoTool = whichBinary('xorriso') || whichBinary('genisoimage') || whichBinary('mkisofs') || null;
  const accels = activeQemu
    ? runCommandQuick(activeQemu, ['-accel', 'help']).split('\n').slice(1).map((s) => s.trim()).filter(Boolean)
    : [];
  let kvmAvailable = false;
  try {
    fs.accessSync('/dev/kvm', fs.constants.R_OK | fs.constants.W_OK);
    kvmAvailable = true;
  } catch { /* no KVM */ }

  let diskTotalBytes = 0;
  let diskFreeBytes = 0;
  try {
    const dfOut = runCommandQuick('df', ['-B1', ROOT_DIR]).split('\n').pop() || '';
    const parts = dfOut.trim().split(/\s+/);
    diskTotalBytes = Number(parts[1]) || 0;
    diskFreeBytes = Number(parts[3]) || 0;
  } catch { /* ignore */ }

  const cpus = os.cpus() || [];
  const loadAvg = os.loadavg()[0] || 0;
  const cpuUsagePct = cpus.length > 0 ? Math.min(100, Math.round((loadAvg / cpus.length) * 100)) : null;

  return {
    serverVersion: '2.1.0',
    platform: isTermux ? 'termux' : os.platform(),
    isTermux,
    arch: os.arch(),
    unameArch: runCommandQuick('uname', ['-m']) || os.arch(),
    hostname: os.hostname(),
    kernel: os.release(),
    cpuModel: cpus[0]?.model || 'N/A',
    cpuCores: cpus.length,
    cpuUsagePct,
    ramTotalBytes: os.totalmem(),
    ramFreeBytes: os.freemem(),
    diskTotalBytes,
    diskFreeBytes,
    uptimeSec: Math.round(os.uptime()),
    storageRoot: ROOT_DIR,
    tokenConfigured: Boolean(API_TOKEN),
    kvmAvailable,
    qemuAvailable: Boolean(activeQemu),
    qemuArm64: Boolean(qemuArm),
    qemuX86_64: Boolean(qemuX86),
    qemuImgAvailable: Boolean(qemuImg),
    qemuVersion,
    qemuArm64Version,
    qemuX86Version,
    qemuArm64Machines,
    qemuX86Machines,
    qemuDisplays,
    cloudInitIsoTool,
    accelerators: accels,
    totalVms: state.vms.length,
    runningVms: state.vms.filter((v) => v.status === 'RUNNING').length,
    dependencies: getDependencies(),
  };
}

function getDependencies() {
  const isTermux = Boolean(process.env.TERMUX_VERSION) || fs.existsSync('/data/data/com.termux/files/usr');
  const checks = [
    { name: 'qemu-img', pkg: 'qemu-utils', required: true },
    { name: 'qemu-system-aarch64', pkg: isTermux ? 'qemu-system-aarch64-headless' : 'qemu-system-arm', required: os.arch() === 'arm64' },
    { name: 'qemu-system-x86_64', pkg: isTermux ? 'qemu-system-x86-64-headless' : 'qemu-system-x86', required: os.arch() === 'x64' },
    { name: 'xorriso', pkg: 'xorriso', required: false },
    { name: 'curl', pkg: 'curl', required: false },
    { name: 'node', pkg: isTermux ? 'nodejs-lts' : 'nodejs', required: true },
  ];
  return checks.map((c) => {
    const binPath = whichBinary(c.name);
    return { name: c.name, package: c.pkg, required: c.required, installed: Boolean(binPath), path: binPath };
  });
}

function createTask(type, title, totalSteps = 1) {
  const task = {
    id: crypto.randomUUID(),
    type,
    title,
    status: 'RUNNING',
    completedSteps: 0,
    totalSteps,
    progressPct: 0,
    message: 'Starting...',
    startedAt: nowIso(),
    finishedAt: null,
    logs: [`[${nowIso()}] Started: ${title}`],
    error: null,
  };
  state.tasks = [task, ...state.tasks].slice(0, 60);
  saveState();
  broadcast({ type: 'task', task });
  return task;
}

function updateTask(task, patch) {
  Object.assign(task, patch);
  if (patch.log) {
    task.logs = [...(task.logs || []), `[${nowIso()}] ${patch.log}`].slice(-80);
    delete task.log;
  }
  if (task.totalSteps > 0 && patch.progressPct === undefined) {
    task.progressPct = Math.min(100, Math.round((task.completedSteps / task.totalSteps) * 100));
  }
  saveState();
  broadcast({ type: 'task', task });
}

function allocatePort(base, field) {
  const used = new Set(state.vms.map((v) => Number(v[field])).filter((n) => n > 0));
  let port = base;
  while (used.has(port) && port < base + 200) port += 1;
  return port;
}

function findQemuBinary(arch) {
  const lower = String(arch || '').toLowerCase();
  if (lower.includes('x86') || lower.includes('amd64')) {
    return whichBinary('qemu-system-x86_64');
  }
  return whichBinary('qemu-system-aarch64');
}

function findUefiFirmware(arch) {
  const lower = String(arch || '').toLowerCase();
  const isArm = lower.includes('arm') || lower.includes('aarch64');
  const prefix = process.env.PREFIX || '/data/data/com.termux/files/usr';
  const candidates = isArm
    ? [
        path.join(prefix, 'share/qemu/edk2-aarch64-code.fd'),
        path.join(DIRS.config, 'edk2-aarch64-code.fd'),
        '/usr/share/AAVMF/AAVMF_CODE.fd',
        '/usr/share/qemu-efi-aarch64/QEMU_EFI.fd',
      ]
    : [
        path.join(prefix, 'share/qemu/edk2-x86_64-code.fd'),
        path.join(DIRS.config, 'edk2-x86_64-code.fd'),
        '/usr/share/OVMF/OVMF_CODE.fd',
      ];
  return candidates.find((p) => fs.existsSync(p)) || null;
}

/**
 * Pure-JS ISO-9660 + Rock Ridge (NoCloud / cidata) image generator.
 * Guarantees cloud-init seed ISO creation succeeds on Termux even when xorriso fails.
 */
function writeNoCloudIso9660(outIso, filesMap) {
  const SECTOR = 2048;
  const both16 = (v) => {
    const b = Buffer.alloc(4);
    b.writeUInt16LE(v, 0);
    b.writeUInt16BE(v, 2);
    return b;
  };
  const both32 = (v) => {
    const b = Buffer.alloc(8);
    b.writeUInt32LE(v, 0);
    b.writeUInt32BE(v, 4);
    return b;
  };
  const padAscii = (s, len) => {
    const b = Buffer.alloc(len, 0x20);
    b.write(String(s).slice(0, len), 0, 'ascii');
    return b;
  };
  const isoDate7 = () => {
    const d = new Date();
    return Buffer.from([
      d.getUTCFullYear() - 1900,
      d.getUTCMonth() + 1,
      d.getUTCDate(),
      d.getUTCHours(),
      d.getUTCMinutes(),
      d.getUTCSeconds(),
      0,
    ]);
  };
  const pvdDate17 = () => {
    const d = new Date();
    const p2 = (n) => String(n).padStart(2, '0');
    const s = `${d.getUTCFullYear()}${p2(d.getUTCMonth() + 1)}${p2(d.getUTCDate())}${p2(d.getUTCHours())}${p2(d.getUTCMinutes())}${p2(d.getUTCSeconds())}00`;
    const b = Buffer.alloc(17, 0);
    b.write(s, 0, 'ascii');
    return b;
  };
  const makeDirRecord = (extent, dataLen, flags, idBuf, suBuf = Buffer.alloc(0)) => {
    const baseLen = 33 + idBuf.length + (idBuf.length % 2 === 0 ? 1 : 0);
    let recLen = baseLen + suBuf.length;
    if (recLen % 2 === 1) recLen += 1;
    const r = Buffer.alloc(recLen, 0);
    r.writeUInt8(recLen, 0);
    r.writeUInt8(0, 1); // ext attr len
    both32(extent).copy(r, 2);
    both32(dataLen).copy(r, 10);
    isoDate7().copy(r, 18);
    r.writeUInt8(flags, 25);
    r.writeUInt8(0, 26); // file unit size
    r.writeUInt8(0, 27); // interleave
    both16(1).copy(r, 28); // volume seq num
    r.writeUInt8(idBuf.length, 32);
    idBuf.copy(r, 33);
    if (suBuf.length > 0) suBuf.copy(r, baseLen);
    return r;
  };

  const entries = Object.entries(filesMap).map(([name, content]) => ({
    name,
    isoName: name.toUpperCase().replace(/[^A-Z0-9_]/g, '_') + ';1',
    buf: Buffer.isBuffer(content) ? content : Buffer.from(String(content), 'utf8'),
    extent: 0,
  }));

  let nextSector = 21;
  for (const e of entries) {
    e.extent = nextSector;
    const sectors = Math.max(1, Math.ceil(e.buf.length / SECTOR));
    nextSector += sectors;
  }
  const totalSectors = nextSector;

  // Rock Ridge SP indicator on '.' entry enables lowercase NM parsing in Linux kernel isofs
  const rrSp = Buffer.from([0x53, 0x50, 0x07, 0x01, 0xbe, 0xef, 0x00]);
  const rootDot = makeDirRecord(20, SECTOR, 0x02, Buffer.from([0x00]), rrSp);
  const rootDotDot = makeDirRecord(20, SECTOR, 0x02, Buffer.from([0x01]));
  const rootSector = Buffer.alloc(SECTOR, 0);
  let off = 0;
  rootDot.copy(rootSector, off); off += rootDot.length;
  rootDotDot.copy(rootSector, off); off += rootDotDot.length;
  for (const e of entries) {
    const nmBytes = Buffer.from(e.name, 'utf8');
    const nm = Buffer.alloc(5 + nmBytes.length);
    nm.write('NM', 0, 'ascii');
    nm.writeUInt8(nm.length, 2);
    nm.writeUInt8(1, 3); // version
    nm.writeUInt8(0, 4); // flags
    nmBytes.copy(nm, 5);
    const rec = makeDirRecord(e.extent, e.buf.length, 0x00, Buffer.from(e.isoName, 'ascii'), nm);
    if (off + rec.length > SECTOR) throw new Error('Seed ISO root directory exceeds 1 sector');
    rec.copy(rootSector, off);
    off += rec.length;
  }

  // Primary Volume Descriptor (sector 16)
  const pvd = Buffer.alloc(SECTOR, 0);
  pvd.writeUInt8(1, 0);
  pvd.write('CD001', 1, 'ascii');
  pvd.writeUInt8(1, 6);
  padAscii('', 32).copy(pvd, 8);
  padAscii('cidata', 32).copy(pvd, 40);
  both32(totalSectors).copy(pvd, 80);
  both16(1).copy(pvd, 120);
  both16(1).copy(pvd, 124);
  both16(SECTOR).copy(pvd, 128);
  both32(10).copy(pvd, 132); // path table size
  pvd.writeUInt32LE(18, 140); // Type L table
  pvd.writeUInt32BE(19, 148); // Type M table
  const pvdRoot = makeDirRecord(20, SECTOR, 0x02, Buffer.from([0x00]));
  pvdRoot.subarray(0, 34).copy(pvd, 156);
  padAscii('CIDATA', 128).copy(pvd, 190);
  padAscii('MOONVM', 128).copy(pvd, 318);
  padAscii('MOONVM', 128).copy(pvd, 446);
  padAscii('MOONVM', 128).copy(pvd, 574);
  const now17 = pvdDate17();
  now17.copy(pvd, 813);
  now17.copy(pvd, 830);
  pvd.writeUInt8(1, 881); // file structure version

  // Volume Descriptor Set Terminator (sector 17)
  const vdTerm = Buffer.alloc(SECTOR, 0);
  vdTerm.writeUInt8(255, 0);
  vdTerm.write('CD001', 1, 'ascii');
  vdTerm.writeUInt8(1, 6);

  // Path tables (sectors 18 and 19)
  const pathL = Buffer.alloc(SECTOR, 0);
  pathL.writeUInt8(1, 0); pathL.writeUInt8(0, 1); pathL.writeUInt32LE(20, 2); pathL.writeUInt16LE(1, 6);
  const pathM = Buffer.alloc(SECTOR, 0);
  pathM.writeUInt8(1, 0); pathM.writeUInt8(0, 1); pathM.writeUInt32BE(20, 2); pathM.writeUInt16BE(1, 6);

  const image = Buffer.alloc(totalSectors * SECTOR, 0);
  pvd.copy(image, 16 * SECTOR);
  vdTerm.copy(image, 17 * SECTOR);
  pathL.copy(image, 18 * SECTOR);
  pathM.copy(image, 19 * SECTOR);
  rootSector.copy(image, 20 * SECTOR);
  for (const e of entries) {
    e.buf.copy(image, e.extent * SECTOR);
  }
  fs.mkdirSync(path.dirname(outIso), { recursive: true });
  fs.rmSync(outIso, { force: true });
  fs.writeFileSync(outIso, image);
  return outIso;
}

function createNoCloudSeedIso(outIso, seedDir, filesMap, logWarn = () => {}, logInfo = () => {}) {
  fs.mkdirSync(path.dirname(outIso), { recursive: true });
  fs.rmSync(outIso, { force: true });
  // Prefer built-in pure-JS ISO-9660 + Rock Ridge writer (zero Termux xorriso failures, <5ms)
  try {
    writeNoCloudIso9660(outIso, filesMap);
    logInfo(`Built cloud-init seed ISO (${path.basename(outIso)}) via built-in ISO-9660 writer.`);
    return outIso;
  } catch (err) {
    logWarn(`Built-in ISO writer failed (${err.message}); falling back to xorriso.`);
  }
  const isoTool = whichBinary('xorriso') || whichBinary('genisoimage') || whichBinary('mkisofs') || null;
  if (isoTool) {
    const isXorriso = path.basename(isoTool) === 'xorriso';
    const attempts = isXorriso
      ? [
          ['-as', 'mkisofs', '-o', outIso, '-V', 'cidata', '-R', '-J', seedDir],
          ['-as', 'mkisofs', '-o', outIso, '-V', 'cidata', '-R', seedDir],
        ]
      : [
          ['-output', outIso, '-volid', 'cidata', '-joliet', '-rock', seedDir],
          ['-output', outIso, '-volid', 'cidata', '-rock', seedDir],
        ];
    for (const args of attempts) {
      fs.rmSync(outIso, { force: true });
      const res = spawnSync(isoTool, args, { encoding: 'utf8', timeout: 20000 });
      if (res.status === 0 && fs.existsSync(outIso) && fs.statSync(outIso).size >= 32768) {
        return outIso;
      }
      const stderrSnippet = String(res.stderr || res.error?.message || '').trim().split('\n').slice(-2).join(' | ');
      logWarn(`${path.basename(isoTool)} attempt failed (${stderrSnippet || 'exit ' + res.status})`);
    }
  }
  throw new Error('Failed to build cloud-init seed ISO.');
}

function sendQmpCommand(port, executeCmd) {
  return new Promise((resolve, reject) => {
    const socket = net.createConnection({ host: '127.0.0.1', port: Number(port) });
    let settled = false;
    const timer = setTimeout(() => {
      if (!settled) {
        settled = true;
        socket.destroy();
        reject(new Error(`QMP timeout on port ${port}`));
      }
    }, 3000);
    socket.on('error', (err) => {
      clearTimeout(timer);
      if (!settled) { settled = true; reject(err); }
    });
    socket.on('connect', () => {
      socket.write(JSON.stringify({ execute: 'qmp_capabilities' }) + '\n');
      setTimeout(() => {
        socket.write(JSON.stringify({ execute: executeCmd }) + '\n');
      }, 150);
    });
    socket.on('data', (chunk) => {
      const text = chunk.toString('utf8');
      if (text.includes('"return"')) {
        clearTimeout(timer);
        if (!settled) {
          settled = true;
          socket.end();
          resolve(text.trim());
        }
      }
    });
  });
}

function downloadIsoStreaming(urlStr, filename, expectedSha256, allowAnyHttps = false, targetDir = 'isos') {
  const parsed = new URL(urlStr);
  if (parsed.protocol !== 'https:') {
    throw new Error('Only HTTPS image downloads are permitted.');
  }
  if (!allowAnyHttps && !ALLOWED_ISO_HOSTS.has(parsed.hostname)) {
    throw new Error(`Host '${parsed.hostname}' is not in the trusted OS mirror allowlist.`);
  }
  const isDiskTarget = targetDir === 'disks' || targetDir === 'debian12';
  const baseDir = targetDir === 'debian12' ? DIRS.debian12 : (isDiskTarget ? DIRS.disks : DIRS.isos);
  fs.mkdirSync(baseDir, { recursive: true });
  const fallbackName = isDiskTarget ? 'image.qcow2' : 'image.iso';
  const safeName = safeId(filename, fallbackName);
  const destPath = path.join(baseDir, safeName);
  const partPath = destPath + '.part';
  const task = createTask('DOWNLOAD_ISO', `Download ${isDiskTarget ? 'Image' : 'ISO'}: ${safeName}`, 100);
  const ctrl = { cancelled: false, req: null };
  activeDownloads.set(task.id, ctrl);

  const runFetch = (targetUrl, redirectsLeft = 5) => {
    const u = new URL(targetUrl);
    if (u.protocol !== 'https:') {
      updateTask(task, { status: 'FAILED', error: 'Refused insecure HTTP redirect.', finishedAt: nowIso() });
      activeDownloads.delete(task.id);
      return;
    }
    const req = https.get(u, { headers: { 'User-Agent': 'MoonVM/2.0' } }, (res) => {
      if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location && redirectsLeft > 0) {
        res.resume();
        const nextUrl = new URL(res.headers.location, u).toString();
        runFetch(nextUrl, redirectsLeft - 1);
        return;
      }
      if (res.statusCode !== 200) {
        res.resume();
        updateTask(task, { status: 'FAILED', error: `HTTP ${res.statusCode} downloading ISO`, finishedAt: nowIso() });
        activeDownloads.delete(task.id);
        return;
      }

      const total = Number(res.headers['content-length'] || 0);
      let downloaded = 0;
      const startMs = Date.now();
      let lastReportMs = 0;
      const hash = crypto.createHash('sha256');
      const out = fs.createWriteStream(partPath);

      res.on('data', (chunk) => {
        if (ctrl.cancelled) {
          req.destroy();
          out.destroy();
          try { fs.unlinkSync(partPath); } catch { /* ignore */ }
          updateTask(task, { status: 'CANCELLED', message: 'Cancelled by user', finishedAt: nowIso() });
          activeDownloads.delete(task.id);
          return;
        }
        downloaded += chunk.length;
        hash.update(chunk);
        const now = Date.now();
        if (now - lastReportMs > 400) {
          lastReportMs = now;
          const elapsedSec = Math.max(0.1, (now - startMs) / 1000);
          const speed = Math.round(downloaded / elapsedSec);
          const pct = total > 0 ? Math.min(99, Math.round((downloaded / total) * 100)) : 0;
          const etaSec = total > 0 && speed > 0 ? Math.round((total - downloaded) / speed) : null;
          updateTask(task, {
            completedSteps: pct,
            progressPct: pct,
            bytesDone: downloaded,
            bytesTotal: total,
            speedBps: speed,
            etaSec,
            message: `${(downloaded / 1048576).toFixed(1)} MB` + (total > 0 ? ` / ${(total / 1048576).toFixed(1)} MB` : ''),
          });
        }
      });

      res.pipe(out);
      out.on('finish', () => {
        out.close(() => {
          if (ctrl.cancelled) return;
          const actualSha = hash.digest('hex');
          if (expectedSha256 && expectedSha256.trim().length === 64 && actualSha.toLowerCase() !== expectedSha256.trim().toLowerCase()) {
            try { fs.unlinkSync(partPath); } catch { /* ignore */ }
            updateTask(task, {
              status: 'FAILED',
              error: `SHA-256 mismatch! Expected ${expectedSha256.slice(0, 12)}..., got ${actualSha.slice(0, 12)}...`,
              finishedAt: nowIso(),
              log: 'Checksum verification failed; removed corrupted file.',
            });
            activeDownloads.delete(task.id);
            return;
          }
          fs.renameSync(partPath, destPath);
          const record = {
            filename: safeName,
            path: destPath,
            sizeBytes: downloaded,
            sha256: actualSha,
            sourceUrl: urlStr,
            downloadedAt: nowIso(),
          };
          state.isos = [record, ...state.isos.filter((i) => i.filename !== safeName)];
          updateTask(task, {
            status: 'COMPLETED',
            completedSteps: 100,
            progressPct: 100,
            message: `Saved ${safeName} (${(downloaded / 1048576).toFixed(1)} MB)`,
            finishedAt: nowIso(),
            log: `Verified SHA-256: ${actualSha}`,
          });
          broadcast({ type: 'iso', iso: record });
          activeDownloads.delete(task.id);
        });
      });
      out.on('error', (err) => {
        updateTask(task, { status: 'FAILED', error: err.message, finishedAt: nowIso() });
        activeDownloads.delete(task.id);
      });
    });
    ctrl.req = req;
    req.on('error', (err) => {
      if (!ctrl.cancelled) {
        updateTask(task, { status: 'FAILED', error: err.message, finishedAt: nowIso() });
      }
      activeDownloads.delete(task.id);
    });
  };

  runFetch(urlStr);
  return { taskId: task.id, filename: safeName, path: destPath };
}

function buildCloudInitSeedIso(vmId, vmName, username = 'debian', password = null, desktopMode = false, arch = 'aarch64') {
  const isoTool = whichBinary('xorriso') || whichBinary('genisoimage') || whichBinary('mkisofs');
  if (!isoTool) return null;
  const seedDir = path.join(DIRS.tmp, `seed_${safeId(vmId)}`);
  fs.mkdirSync(seedDir, { recursive: true });
  const hostname = safeId(vmName, 'moonvm-debian').toLowerCase().replace(/[^a-z0-9-]/g, '-').slice(0, 32) || 'moonvm-debian';
  const metaData = `instance-id: ${safeId(vmId)}\nlocal-hostname: ${hostname}\n`;
  const isAmd64 = String(arch).toLowerCase().includes('x86') || String(arch).toLowerCase().includes('amd64');
  const resolvedPassword = (typeof password === 'string' && password.trim().length > 0)
    ? password.trim()
    : crypto.randomBytes(12).toString('base64url');

  const baseUserData = [
    '#cloud-config',
    `hostname: ${hostname}`,
    'manage_etc_hosts: true',
    'ssh_pwauth: true',
    'disable_root: false',
    'package_update: false',
    'chpasswd:',
    '  expire: false',
    '  list: |',
    `    root:${resolvedPassword}`,
    `    ${username}:${resolvedPassword}`,
    'users:',
    `  - name: ${username}`,
    '    groups: [sudo, audio, video, netdev, plugdev]',
    '    sudo: ALL=(ALL) NOPASSWD:ALL',
    '    shell: /bin/bash',
    '    lock_passwd: false',
  ];

  if (desktopMode) {
    const coreDesktopPkgs = [
      'xfce4', 'xfce4-goodies', 'xfce4-session', 'xfce4-panel', 'xfdesktop4', 'xfwm4',
      'xfce4-settings', 'xfce4-appfinder', 'xfce4-terminal', 'xfce4-taskmanager',
      'xfce4-screenshooter', 'xfce4-power-manager', 'xfce4-notifyd', 'xfce4-pulseaudio-plugin',
      'thunar', 'thunar-archive-plugin', 'exo-utils', 'gvfs', 'gvfs-backends', 'tumbler',
      'dbus-x11', 'xorg', 'xinit', 'lightdm', 'lightdm-gtk-greeter',
      'xdg-utils', 'xdg-user-dirs', 'policykit-1', 'desktop-base',
    ].join(' ');
    const coreAppsPkgs = [
      'chromium', 'mousepad', 'engrampa', 'galculator',
      'libreoffice-writer', 'libreoffice-calc', 'libreoffice-impress',
      'gimp', 'ristretto', 'imagemagick', 'ffmpeg',
      'pulseaudio', 'pavucontrol', 'alsa-utils', 'libasound2-plugins',
      'gstreamer1.0-plugins-base', 'gstreamer1.0-plugins-good', 'gstreamer1.0-libav',
    ].join(' ');
    const coreToolsPkgs = [
      'python3', 'git', 'nano', 'vim', 'htop', 'tmux', 'curl', 'wget', 'unzip', 'zip',
      'jq', 'xterm', 'net-tools', 'iproute2', 'dnsutils', 'iputils-ping',
      'traceroute', 'whois', 'procps', 'sudo',
      'fonts-noto-core', 'fonts-noto-color-emoji', 'fonts-dejavu', 'fonts-liberation', 'fonts-roboto',
      'adwaita-icon-theme', 'tango-icon-theme', 'xrdp',
    ].join(' ');
    const optionalPkgs = [
      'flatpak', 'bubblewrap', 'xdg-desktop-portal', 'zenity',
      'papirus-icon-theme', 'p7zip-full', 'unrar-free', 'cabextract', 'icoutils',
      'ripgrep', 'neofetch',
    ].join(' ');

    const provisionScript = [
      '#!/bin/bash',
      'set -uo pipefail',
      'MARKER="/var/lib/moonvm/desktop-ready"',
      'LOG="/var/log/moonvm-desktop-setup.log"',
      'STATUS_TXT="/var/lib/moonvm/status"',
      'STATUS_JSON="/var/lib/moonvm/desktop-status.json"',
      'mkdir -p /var/lib/moonvm /etc/lightdm/lightdm.conf.d /usr/share/mime/packages /usr/local/bin',
      'if [ -f "$MARKER" ]; then exit 0; fi',
      'exec >>"$LOG" 2>&1',
      'echo "PREPARING" > "$STATUS_TXT"',
      'export DEBIAN_FRONTEND=noninteractive',
      'MISSING_CORE=()',
      'MISSING_OPTIONAL=()',
      'apt_recover() {',
      '  dpkg --configure -a || true',
      '  apt-get install -f -y || true',
      '}',
      'apt_retry() {',
      '  local desc="$1"; shift',
      '  local attempt=1',
      '  while [ "$attempt" -le 3 ]; do',
      '    echo "[INFO] ($attempt/3) $desc"',
      '    if "$@"; then return 0; fi',
      '    echo "[WARN] Failed attempt $attempt for: $desc"',
      '    apt_recover',
      '    attempt=$((attempt + 1))',
      '    sleep 3',
      '  done',
      '  echo "[ERROR] Exhausted retries for: $desc"',
      '  return 1',
      '}',
      'write_status_json() {',
      '  local state="$1"',
      '  local wine_ok="$2"',
      '  local mc mo',
      '  mc=$(printf \'"%s",\' "${MISSING_CORE[@]+"${MISSING_CORE[@]}"}" | sed \'s/,$//\')',
      '  mo=$(printf \'"%s",\' "${MISSING_OPTIONAL[@]+"${MISSING_OPTIONAL[@]}"}" | sed \'s/,$//\')',
      '  printf \'{"state":"%s","updatedAt":"%s","arch":"%s","wineReady":%s,"soberCompatible":false,"soberNote":"Incompatible under TCG without Vulkan passthrough","missingCore":[%s],"missingOptional":[%s]}\\n\' \\',
      '    "$state" "$(date -u +"%Y-%m-%dT%H:%M:%SZ")" "$(dpkg --print-architecture 2>/dev/null || uname -m)" "$wine_ok" "$mc" "$mo" > "$STATUS_JSON"',
      '  echo "$state" > "$STATUS_TXT"',
      '}',
      // Mandatory APT update & core desktop/app installation (NO || true)
      'if ! apt_retry "apt-get update" apt-get update -y; then',
      '  MISSING_CORE+=("apt-update")',
      '  write_status_json "ERROR" "false"',
      '  exit 1',
      'fi',
      `if ! apt_retry "Install core XFCE4 desktop" apt-get install -y --no-install-recommends ${coreDesktopPkgs}; then`,
      '  MISSING_CORE+=("xfce4-core")',
      'fi',
      `if ! apt_retry "Install core desktop apps & audio" apt-get install -y --no-install-recommends ${coreAppsPkgs}; then`,
      '  MISSING_CORE+=("core-apps")',
      'fi',
      `if ! apt_retry "Install core CLI, network, fonts & themes" apt-get install -y --no-install-recommends ${coreToolsPkgs}; then`,
      '  MISSING_CORE+=("core-tools")',
      'fi',
      // Optional suite (failures downgrade to DEGRADED rather than silent DESKTOP_READY)
      `for pkg in ${optionalPkgs}; do`,
      '  if ! apt_retry "Install optional package $pkg" apt-get install -y --no-install-recommends "$pkg"; then',
      '    MISSING_OPTIONAL+=("$pkg")',
      '  fi',
      'done',
      'if command -v flatpak >/dev/null 2>&1; then',
      '  flatpak remote-add --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo || MISSING_OPTIONAL+=("flathub-remote")',
      'fi',
      // Windows compatibility (Wine64 everywhere; wine32:i386 ONLY on amd64)
      'WINE_READY="false"',
      ...(isAmd64
        ? [
          'if dpkg --add-architecture i386 && apt_retry "apt-get update (i386)" apt-get update -y && apt_retry "Install Wine (amd64+i386)" apt-get install -y wine wine64 wine32:i386 wine64-preloader fonts-wine; then WINE_READY="true"; else MISSING_OPTIONAL+=("wine"); fi',
        ]
        : [
          'if apt_retry "Install Wine (wine64)" apt-get install -y wine wine64 wine64-preloader fonts-wine; then WINE_READY="true"; else MISSING_OPTIONAL+=("wine64"); fi',
        ]),
      // Custom Wine launcher with per-VM persistent WINEPREFIX and clear error reporting
      `cat > /usr/local/bin/moonvm-wine-launcher <<'WINEEOF'`,
      '#!/usr/bin/env bash',
      'set -u',
      'TARGET="${1:-}"',
      'WINE_BIN="$(command -v wine64 || command -v wine || true)"',
      'if [ -z "$WINE_BIN" ]; then',
      '  MSG="Wine runtime is not installed or unsupported on architecture $(uname -m). Check MoonVM Diagnostics."',
      '  command -v zenity >/dev/null 2>&1 && zenity --error --title="MoonVM Wine Launcher" --text="$MSG" || echo "[ERROR] $MSG" >&2',
      '  exit 1',
      'fi',
      'export WINEPREFIX="${MOONVM_WINEPREFIX:-$HOME/.wine-moonvm}"',
      'mkdir -p "$WINEPREFIX"',
      'if [ -z "$TARGET" ]; then exec "$WINE_BIN" winefile; fi',
      'case "${TARGET,,}" in',
      '  *.msi) exec "$WINE_BIN" msiexec /i "$TARGET" ;;',
      '  *.lnk) exec "$WINE_BIN" start /unix "$TARGET" ;;',
      '  *)     exec "$WINE_BIN" "$TARGET" ;;',
      'esac',
      'WINEEOF',
      'chmod +x /usr/local/bin/moonvm-wine-launcher',
      // MIME associations so Engrampa never hijacks .exe/.msi/.lnk
      `cat > /usr/share/mime/packages/moonvm-windows.xml <<'MIMEEOF'`,
      '<?xml version="1.0" encoding="UTF-8"?>',
      '<mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">',
      '  <mime-type type="application/x-ms-dos-executable"><comment>Windows Executable</comment><glob pattern="*.exe"/></mime-type>',
      '  <mime-type type="application/x-msi"><comment>Windows Installer</comment><glob pattern="*.msi"/></mime-type>',
      '  <mime-type type="application/x-ms-lnk"><comment>Windows Shortcut</comment><glob pattern="*.lnk"/></mime-type>',
      '</mime-info>',
      'MIMEEOF',
      `cat > /usr/share/applications/moonvm-wine-launcher.desktop <<'WDESK'`,
      '[Desktop Entry]',
      'Version=1.0',
      'Type=Application',
      'Name=Run Windows Application (Wine)',
      'Exec=/usr/local/bin/moonvm-wine-launcher %f',
      'Icon=wine',
      'Terminal=false',
      'MimeType=application/x-ms-dos-executable;application/vnd.microsoft.portable-executable;application/x-msdownload;application/x-msi;application/x-ms-shortcut;application/x-ms-lnk;application/x-wine-extension-lnk;',
      'Categories=Utility;Emulator;',
      'WDESK',
      'command -v update-mime-database >/dev/null 2>&1 && update-mime-database /usr/share/mime || true',
      'command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database /usr/share/applications || true',
      // LightDM auto-login straight into XFCE desktop
      `cat > /etc/lightdm/lightdm.conf.d/50-moonvm-autologin.conf <<'LDEOF'`,
      '[Seat:*]',
      `autologin-user=${username}`,
      'autologin-user-timeout=0',
      'user-session=xfce',
      'LDEOF',
      // Wallpaper, XFCE settings, default apps, hotkeys & conditional launchers (NO noVNC)
      `HOME_DIR="/home/${username}"`,
      'mkdir -p "$HOME_DIR/Desktop" "$HOME_DIR/.config/xfce4/xfconf/xfce-perchannel-xml" "$HOME_DIR/.local/share/backgrounds"',
      `cat > "$HOME_DIR/.local/share/backgrounds/moonvm-xfce-blue.svg" <<'SVGEOF'`,
      '<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="800" viewBox="0 0 1280 800">',
      '<defs><radialGradient id="bg" cx="50%" cy="48%" r="68%"><stop offset="0%" stop-color="#1E90CC"/><stop offset="55%" stop-color="#1473AD"/><stop offset="100%" stop-color="#0B4A77"/></radialGradient></defs>',
      '<rect width="1280" height="800" fill="url(#bg)"/>',
      '<g transform="translate(640,400)" fill="#07131D" opacity="0.88"><ellipse cx="0" cy="10" rx="52" ry="30"/><circle cx="-38" cy="-20" r="14"/><circle cx="-18" cy="-26" r="11"/><circle cx="48" cy="-4" r="12"/><path d="M-50 18 Q-95 45 -112 20" stroke="#07131D" stroke-width="6" fill="none" stroke-linecap="round"/></g>',
      '</svg>',
      'SVGEOF',
      'WALL="/usr/share/backgrounds/xfce/xfce-blue.jpg"',
      '[ -f "$WALL" ] || WALL="$HOME_DIR/.local/share/backgrounds/moonvm-xfce-blue.svg"',
      `cat > "$HOME_DIR/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-desktop.xml" <<XMLEOF`,
      '<?xml version="1.0" encoding="UTF-8"?>',
      '<channel name="xfce4-desktop" version="1.0"><property name="backdrop" type="empty"><property name="screen0" type="empty"><property name="monitor0" type="empty"><property name="workspace0" type="empty"><property name="color-style" type="int" value="0"/><property name="image-style" type="int" value="5"/><property name="last-image" type="string" value="$WALL"/></property></property><property name="monitorVirtual-1" type="empty"><property name="workspace0" type="empty"><property name="color-style" type="int" value="0"/><property name="image-style" type="int" value="5"/><property name="last-image" type="string" value="$WALL"/></property></property></property></property></channel>',
      'XMLEOF',
      `cat > "$HOME_DIR/.config/xfce4/helpers.rc" <<'HELPEOF'`,
      'WebBrowser=chromium',
      'FileManager=Thunar',
      'TerminalEmulator=xfce4-terminal',
      'HELPEOF',
      `cat > "$HOME_DIR/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-keyboard-shortcuts.xml" <<'KBEOF'`,
      '<?xml version="1.0" encoding="UTF-8"?>',
      '<channel name="xfce4-keyboard-shortcuts" version="1.0"><property name="commands" type="empty"><property name="custom" type="empty"><property name="F2" type="string" value="xfce4-appfinder"/><property name="F3" type="string" value="thunar"/><property name="F4" type="string" value="xfce4-terminal"/><property name="&lt;Super&gt;e" type="string" value="thunar"/><property name="&lt;Super&gt;b" type="string" value="chromium --no-sandbox"/><property name="&lt;Primary&gt;&lt;Shift&gt;Escape" type="string" value="xfce4-taskmanager"/><property name="&lt;Primary&gt;&lt;Alt&gt;t" type="string" value="xfce4-terminal"/><property name="Print" type="string" value="xfce4-screenshooter"/></property></property></channel>',
      'KBEOF',
      'mk_sc() { if command -v "$5" >/dev/null 2>&1; then printf "[Desktop Entry]\\nVersion=1.0\\nType=Application\\nName=%s\\nExec=%s\\nIcon=%s\\nTerminal=false\\n" "$2" "$3" "$4" > "$HOME_DIR/Desktop/$1"; chmod +x "$HOME_DIR/Desktop/$1"; fi; }',
      'CHROME_BIN="$(command -v chromium || command -v chromium-browser || true)"',
      '[ -n "$CHROME_BIN" ] && mk_sc Chromium.desktop Chromium "$CHROME_BIN --no-sandbox" chromium "$(basename "$CHROME_BIN")"',
      'mk_sc FileSystem.desktop "File System" "thunar /" drive-harddisk thunar',
      `mk_sc Home.desktop Home "thunar $HOME_DIR" user-home thunar`,
      'mk_sc Terminal.desktop "Terminal (F4)" xfce4-terminal utilities-terminal xfce4-terminal',
      'mk_sc TaskManager.desktop "Task Manager" xfce4-taskmanager utilities-system-monitor xfce4-taskmanager',
      'mk_sc AllApps.desktop "All Applications" xfce4-appfinder applications-other xfce4-appfinder',
      'mk_sc TextEditor.desktop "Text Editor" mousepad accessories-text-editor mousepad',
      'mk_sc ArchiveManager.desktop "Archive Manager" engrampa package-x-generic engrampa',
      'mk_sc Calculator.desktop Calculator galculator accessories-calculator galculator',
      'mk_sc ImageViewer.desktop "Image Viewer" ristretto ristretto ristretto',
      'mk_sc GIMP.desktop GIMP gimp gimp gimp',
      'mk_sc LibreWriter.desktop "LibreOffice Writer" "libreoffice --writer" libreoffice-writer libreoffice',
      'mk_sc LibreCalc.desktop "LibreOffice Calc" "libreoffice --calc" libreoffice-calc libreoffice',
      'mk_sc LibreImpress.desktop "LibreOffice Impress" "libreoffice --impress" libreoffice-impress libreoffice',
      'if [ "$WINE_READY" = "true" ]; then mk_sc WineLauncher.desktop "Run Windows Application (Wine)" /usr/local/bin/moonvm-wine-launcher wine moonvm-wine-launcher; fi',
      // Default MIME associations for user
      `su - ${username} -c 'xdg-mime default chromium.desktop x-scheme-handler/http x-scheme-handler/https text/html 2>/dev/null || true; xdg-mime default moonvm-wine-launcher.desktop application/x-ms-dos-executable application/vnd.microsoft.portable-executable application/x-msdownload application/x-msi application/x-ms-shortcut application/x-ms-lnk application/x-wine-extension-lnk 2>/dev/null || true' || true`,
      `chown -R ${username}:${username} "$HOME_DIR"`,
      // Strict binary verification gate before writing desktop-ready marker
      'for req in xfce4-session xfwm4 xfce4-panel xfdesktop xfce4-terminal xfce4-taskmanager thunar mousepad engrampa galculator ristretto libreoffice gimp ffmpeg pulseaudio lightdm; do',
      '  if ! command -v "$req" >/dev/null 2>&1; then MISSING_CORE+=("bin:$req"); fi',
      'done',
      'if ! command -v chromium >/dev/null 2>&1 && ! command -v chromium-browser >/dev/null 2>&1; then MISSING_CORE+=("bin:chromium"); fi',
      'if [ "${#MISSING_CORE[@]}" -gt 0 ]; then',
      '  echo "[ERROR] Mandatory components missing: ${MISSING_CORE[*]}"',
      '  write_status_json "ERROR" "$WINE_READY"',
      '  exit 2',
      'fi',
      'systemctl enable lightdm',
      'systemctl set-default graphical.target',
      'systemctl enable xrdp || MISSING_OPTIONAL+=("xrdp-service")',
      'if [ "${#MISSING_OPTIONAL[@]}" -gt 0 ]; then',
      '  write_status_json "DEGRADED" "$WINE_READY"',
      'else',
      '  write_status_json "DESKTOP_READY" "$WINE_READY"',
      'fi',
      'date -u +"%Y-%m-%dT%H:%M:%SZ" > "$MARKER"',
      'systemctl start lightdm || reboot',
    ].join('\n');

    baseUserData.push('write_files:');
    baseUserData.push('  - path: /usr/local/sbin/moonvm-setup-desktop.sh');
    baseUserData.push('    permissions: "0755"');
    baseUserData.push('    content: |');
    for (const line of provisionScript.split('\n')) {
      baseUserData.push(`      ${line}`);
    }
    baseUserData.push('runcmd:');
    baseUserData.push('  - [ /bin/bash, /usr/local/sbin/moonvm-setup-desktop.sh ]');
  }

  const userData = baseUserData.join('\n') + '\n';
  fs.writeFileSync(path.join(seedDir, 'meta-data'), metaData, 'utf8');
  fs.writeFileSync(path.join(seedDir, 'user-data'), userData, 'utf8');
  const outIso = path.join(DIRS.config, `cidata_${safeId(vmId)}.iso`);
  try {
    return createNoCloudSeedIso(
      outIso,
      seedDir,
      { 'meta-data': metaData, 'user-data': userData },
      (m) => appendLog('WARN', m, vmId),
      (m) => appendLog('INFO', m, vmId)
    );
  } catch (err) {
    appendLog('WARN', `cloud-init seed generation skipped: ${err.message}`, vmId);
    return null;
  } finally {
    try { fs.rmSync(seedDir, { recursive: true, force: true }); } catch { /* ignore */ }
  }
}

function createDiskImage(diskPath, format, sizeGb) {
  return new Promise((resolve, reject) => {
    const qemuImg = whichBinary('qemu-img');
    if (!qemuImg) {
      return reject(new Error('qemu-img is not installed. Run Dependency Installer first.'));
    }
    const fmt = format === 'raw' ? 'raw' : 'qcow2';
    const clampedGb = Math.max(1, Math.min(512, Number(sizeGb) || 16));
    const child = spawn(qemuImg, ['create', '-f', fmt, diskPath, `${clampedGb}G`], { stdio: ['ignore', 'pipe', 'pipe'] });
    let errOut = '';
    child.stderr.on('data', (d) => { errOut += d.toString(); });
    child.on('error', reject);
    child.on('close', (code) => {
      if (code === 0) resolve({ diskPath, format: fmt, sizeGb: clampedGb });
      else reject(new Error(errOut.trim() || `qemu-img exited with code ${code}`));
    });
  });
}

function createOverlayDisk(basePath, overlayPath, sizeGb) {
  return new Promise((resolve, reject) => {
    const qemuImg = whichBinary('qemu-img');
    if (!qemuImg) {
      return reject(new Error('qemu-img is not installed. Run Dependency Installer first.'));
    }
    if (!fs.existsSync(basePath)) {
      return reject(new Error(`Base QCOW2 image missing at ${basePath}`));
    }
    try {
      execFileSync(qemuImg, ['info', basePath], { stdio: 'ignore', timeout: 8000 });
    } catch {
      return reject(new Error(`Base image at ${basePath} failed qemu-img validation.`));
    }
    const clampedGb = Math.max(4, Math.min(512, Number(sizeGb) || 16));
    const child = spawn(qemuImg, ['create', '-f', 'qcow2', '-F', 'qcow2', '-b', basePath, overlayPath, `${clampedGb}G`], { stdio: ['ignore', 'pipe', 'pipe'] });
    let errOut = '';
    child.stderr.on('data', (d) => { errOut += d.toString(); });
    child.on('error', reject);
    child.on('close', (code) => {
      if (code === 0) resolve({ diskPath: overlayPath, backingFile: basePath, sizeGb: clampedGb });
      else reject(new Error(errOut.trim() || `qemu-img overlay create exited with code ${code}`));
    });
  });
}

function fetchTextHttps(urlStr, redirectsLeft = 4) {
  return new Promise((resolve, reject) => {
    const parsed = new URL(urlStr);
    if (parsed.protocol !== 'https:') return reject(new Error('Only HTTPS checksum fetches allowed.'));
    const req = https.get(parsed, { headers: { 'User-Agent': 'MoonVM/2.1' }, timeout: 12000 }, (res) => {
      if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location && redirectsLeft > 0) {
        res.resume();
        return resolve(fetchTextHttps(new URL(res.headers.location, parsed).toString(), redirectsLeft - 1));
      }
      if (res.statusCode !== 200) {
        res.resume();
        return reject(new Error(`HTTP ${res.statusCode} fetching checksum index`));
      }
      let body = '';
      res.on('data', (c) => { if (body.length < 256000) body += c.toString('utf8'); });
      res.on('end', () => resolve(body));
    });
    req.on('error', reject);
    req.on('timeout', () => req.destroy(new Error('Checksum fetch timed out')));
  });
}

async function computeFileHash(filePath, algo = 'sha512') {
  return new Promise((resolve, reject) => {
    const h = crypto.createHash(algo);
    const rs = fs.createReadStream(filePath);
    rs.on('data', (c) => h.update(c));
    rs.on('error', reject);
    rs.on('end', () => resolve(h.digest('hex')));
  });
}

function buildQemuArgs(vm) {
  const isArm = String(vm.architecture).toLowerCase().includes('arm') || String(vm.architecture).toLowerCase().includes('aarch64');
  const args = ['-name', safeId(vm.name, 'moonvm-guest')];

  let kvmOk = false;
  try {
    fs.accessSync('/dev/kvm', fs.constants.R_OK | fs.constants.W_OK);
    kvmOk = true;
  } catch { /* fallback TCG */ }

  if (isArm) {
    args.push('-machine', 'virt');
    if (kvmOk && os.arch() === 'arm64') {
      args.push('-enable-kvm', '-cpu', 'host');
    } else {
      args.push('-accel', 'tcg,thread=multi', '-cpu', 'cortex-a72');
    }
  } else {
    const binX86 = whichBinary('qemu-system-x86_64');
    const machines = binX86 ? runCommandQuick(binX86, ['-machine', 'help']) : '';
    if (machines.includes('q35')) args.push('-machine', 'q35');
    if (kvmOk && os.arch() === 'x64') {
      args.push('-enable-kvm', '-cpu', 'host');
    } else {
      args.push('-accel', 'tcg,thread=multi', '-cpu', 'max');
    }
  }

  args.push('-m', `${Math.max(128, Math.min(16384, Number(vm.ramMb) || 1024))}M`);
  args.push('-smp', String(Math.max(1, Math.min(16, Number(vm.cpuCores) || 2))));

  if (vm.firmware === 'UEFI') {
    const fw = findUefiFirmware(vm.architecture);
    if (fw) args.push('-bios', fw);
  }

  args.push('-drive', `file=${vm.diskPath},format=${vm.diskFormat === 'raw' ? 'raw' : 'qcow2'},if=virtio,cache=writeback`);
  if (vm.isoPath && fs.existsSync(vm.isoPath)) {
    args.push('-cdrom', vm.isoPath);
    args.push('-boot', 'order=dc');
  } else {
    args.push('-boot', 'order=c');
  }
  if (vm.seedIsoPath && fs.existsSync(vm.seedIsoPath)) {
    args.push('-drive', `file=${vm.seedIsoPath},format=raw,readonly=on,if=virtio`);
  }

  const fwd = vm.sshForwardPort ? `,hostfwd=tcp:127.0.0.1:${Number(vm.sshForwardPort)}-:22` : '';
  args.push('-nic', `user,model=virtio-net-pci${fwd}`);

  if (vm.headless) {
    args.push('-nographic', '-serial', 'mon:stdio');
  } else {
    const displayNum = Math.max(0, Number(vm.vncPort) - 5900);
    args.push('-vnc', `127.0.0.1:${displayNum}`);
    args.push('-device', isArm ? 'virtio-gpu-pci' : 'virtio-vga');
    if (isArm) {
      args.push('-device', 'qemu-xhci', '-device', 'usb-kbd', '-device', 'usb-tablet');
    } else {
      args.push('-usb', '-device', 'usb-kbd', '-device', 'usb-tablet');
    }
  }

  if (vm.audioEnabled) {
    args.push('-audiodev', 'pa,id=snd0,server=tcp:127.0.0.1:4713');
    args.push('-device', 'ich9-intel-hda');
    args.push('-device', 'hda-duplex,audiodev=snd0');
  }

  args.push('-qmp', `tcp:127.0.0.1:${Number(vm.qmpPort)},server,nowait`);
  return args;
}

async function startVm(vm) {
  syncVmLiveStates();
  if (vm.pid && isPidAlive(vm.pid)) {
    throw new Error(`VM '${vm.name}' is already running (PID ${vm.pid}).`);
  }
  const bin = findQemuBinary(vm.architecture);
  if (!bin) {
    throw new Error(`QEMU binary for '${vm.architecture}' is missing. Install QEMU in Setup/Automation first.`);
  }
  if (!fs.existsSync(vm.diskPath)) {
    throw new Error(`Virtual disk missing at ${vm.diskPath}`);
  }
  const availMb = Math.round(os.freemem() / 1048576);
  if (Number(vm.ramMb) > availMb * 1.1) {
    throw new Error(`Insufficient free RAM (${availMb} MB free, VM requests ${vm.ramMb} MB).`);
  }

  const logFile = path.join(DIRS.logs, `${safeId(vm.id)}.log`);
  const outFd = fs.openSync(logFile, 'a');
  const args = buildQemuArgs(vm);
  appendLog('INFO', `Spawning ${path.basename(bin)} ${args.join(' ')}`, vm.id);

  const child = spawn(bin, args, {
    detached: true,
    stdio: ['ignore', outFd, outFd],
  });
  child.unref();
  runningChildren.set(vm.id, child);
  vm.pid = child.pid;
  vm.status = 'STARTING';
  vm.startedAt = nowIso();
  vm.logFile = logFile;
  saveState();
  broadcast({ type: 'vm', vm });

  await new Promise((r) => setTimeout(r, 1200));
  if (!isPidAlive(child.pid)) {
    vm.status = 'ERROR';
    vm.pid = null;
    vm.startedAt = null;
    saveState();
    broadcast({ type: 'vm', vm });
    const tail = fs.existsSync(logFile) ? fs.readFileSync(logFile, 'utf8').slice(-500) : '';
    throw new Error(`QEMU exited immediately. ${tail}`);
  }

  vm.status = 'RUNNING';
  saveState();
  broadcast({ type: 'vm', vm });
  appendLog('INFO', `VM '${vm.name}' is RUNNING (PID ${vm.pid}, VNC :${vm.vncPort})`, vm.id);
  return vm;
}

function readJsonBody(req) {
  return new Promise((resolve, reject) => {
    let raw = '';
    req.on('data', (chunk) => {
      raw += chunk;
      if (raw.length > 1024 * 1024) {
        req.destroy();
        reject(new Error('Request body too large'));
      }
    });
    req.on('end', () => {
      if (!raw.trim()) return resolve({});
      try {
        resolve(JSON.parse(raw));
      } catch {
        reject(new Error('Invalid JSON payload'));
      }
    });
    req.on('error', reject);
  });
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(body);
}

function isAuthorized(req, urlObj) {
  if (urlObj.pathname === '/api/health') return true;
  const auth = req.headers.authorization || '';
  const bearer = auth.startsWith('Bearer ') ? auth.slice(7).trim() : '';
  const qToken = urlObj.searchParams.get('token') || '';
  const candidate = bearer || qToken;
  if (!candidate || candidate.length !== API_TOKEN.length) return false;
  return crypto.timingSafeEqual(Buffer.from(candidate), Buffer.from(API_TOKEN));
}

function encodeWsText(text) {
  const payload = Buffer.from(text, 'utf8');
  const len = payload.length;
  let header;
  if (len < 126) {
    header = Buffer.from([0x81, len]);
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x81;
    header[1] = 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x81;
    header[1] = 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }
  return Buffer.concat([header, payload]);
}

function broadcast(obj) {
  if (wsClients.size === 0) return;
  const frame = encodeWsText(JSON.stringify(obj));
  for (const sock of wsClients) {
    try { sock.write(frame); } catch { wsClients.delete(sock); }
  }
}

const server = http.createServer(async (req, res) => {
  const urlObj = new URL(req.url || '/', `http://${BIND_HOST}:${BIND_PORT}`);
  const p = urlObj.pathname;

  if (!isAuthorized(req, urlObj)) {
    return sendJson(res, 401, { error: 'Unauthorized: invalid or missing API token' });
  }

  try {
    if (req.method === 'GET' && p === '/api/health') {
      return sendJson(res, 200, { ok: true, server: 'moonvm-automation', version: '2.4.0', tokenRequired: true });
    }

    if (req.method === 'GET' && p === '/api/system') {
      return sendJson(res, 200, collectSystemInfo());
    }

    if (req.method === 'GET' && p === '/api/system/dependencies') {
      return sendJson(res, 200, { dependencies: getDependencies() });
    }

    if (req.method === 'POST' && p === '/api/system/dependencies') {
      const isTermux = Boolean(process.env.TERMUX_VERSION) || fs.existsSync('/data/data/com.termux/files/usr');
      const task = createTask('INSTALL_DEPS', 'Install QEMU & Dependencies', 2);
      const pm = isTermux ? 'pkg' : 'apt-get';
      const pkgs = isTermux
        ? ['qemu-utils', 'qemu-system-aarch64-headless', 'qemu-system-x86-64-headless', 'xorriso', 'netcat-openbsd', 'curl']
        : ['qemu-utils', 'qemu-system-x86', 'ovmf', 'xorriso', 'curl'];
      const child = spawn(pm, ['install', '-y', ...pkgs], { stdio: ['ignore', 'pipe', 'pipe'] });
      child.stdout.on('data', (d) => updateTask(task, { log: d.toString().trim().slice(0, 200) }));
      child.stderr.on('data', (d) => updateTask(task, { log: d.toString().trim().slice(0, 200) }));
      child.on('close', (code) => {
        if (code === 0) {
          updateTask(task, { status: 'COMPLETED', completedSteps: 2, progressPct: 100, message: 'Dependencies installed', finishedAt: nowIso() });
        } else {
          updateTask(task, { status: 'FAILED', error: `${pm} exited with code ${code}`, finishedAt: nowIso() });
        }
      });
      return sendJson(res, 202, { taskId: task.id });
    }

    if (req.method === 'GET' && p === '/api/isos') {
      const files = fs.readdirSync(DIRS.isos)
        .filter((f) => !f.endsWith('.part'))
        .map((f) => {
          const full = path.join(DIRS.isos, f);
          const stat = fs.statSync(full);
          const meta = state.isos.find((i) => i.filename === f) || {};
          return { filename: f, path: full, sizeBytes: stat.size, sha256: meta.sha256 || null, downloadedAt: meta.downloadedAt || stat.mtime.toISOString() };
        });
      return sendJson(res, 200, { isos: files });
    }

    if (req.method === 'POST' && p === '/api/isos/download') {
      const body = await readJsonBody(req);
      if (!body.url || !body.filename) {
        return sendJson(res, 400, { error: 'url and filename are required' });
      }
      const targetDir = body.targetDir === 'debian12' ? 'debian12' : (body.targetDir === 'disks' ? 'disks' : 'isos');
      const started = downloadIsoStreaming(body.url, body.filename, body.sha256 || null, Boolean(body.allowCustomHttps), targetDir);
      return sendJson(res, 202, started);
    }

    if (req.method === 'GET' && p === '/api/vms') {
      syncVmLiveStates();
      return sendJson(res, 200, { vms: state.vms });
    }

    if (req.method === 'POST' && p === '/api/vms/create') {
      const body = await readJsonBody(req);
      const name = String(body.name || '').trim();
      if (!name) return sendJson(res, 400, { error: 'VM name is required' });
      const id = 'vm_' + crypto.randomUUID().slice(0, 8);
      const diskFormat = body.diskFormat === 'raw' ? 'raw' : 'qcow2';
      const diskGb = Math.max(2, Math.min(512, Number(body.diskGb) || 16));
      const isDesktopPreset = Boolean(body.desktopSetup) || String(body.osId || '').startsWith('debian-12-desktop');
      const archStr = String(body.architecture || (os.arch() === 'arm64' ? 'aarch64' : 'x86_64'));
      const isAmd64 = archStr.toLowerCase().includes('x86') || archStr.toLowerCase().includes('amd64');
      const requestedExisting = body.existingDiskPath && typeof body.existingDiskPath === 'string'
        ? path.resolve(body.existingDiskPath)
        : null;
      const existingDisk = requestedExisting && isInsideRoot(requestedExisting) && requestedExisting.startsWith(path.resolve(DIRS.disks) + path.sep)
        ? requestedExisting
        : null;
      const useOverlay = Boolean(body.useOverlay) && Boolean(existingDisk);
      const targetDir = isDesktopPreset ? DIRS.debian12 : DIRS.disks;
      fs.mkdirSync(targetDir, { recursive: true });
      const diskPath = useOverlay
        ? path.join(targetDir, `${safeId(name)}_${id}.qcow2`)
        : (existingDisk || path.join(targetDir, `${safeId(name)}_${id}.${diskFormat}`));

      const task = createTask('CREATE_VM', `Create VM: ${name}`, body.autoStart ? 3 : 2);
      let backingFile = null;
      if (useOverlay) {
        if (fs.existsSync(existingDisk)) {
          updateTask(task, { completedSteps: 1, message: `Creating QCOW2 overlay from ${path.basename(existingDisk)}...` });
          await createOverlayDisk(existingDisk, diskPath, diskGb);
          backingFile = existingDisk;
        } else {
          return sendJson(res, 409, { error: `Base image ${path.basename(existingDisk)} is still downloading. Wait for download to complete before creating overlay.` });
        }
      } else if (existingDisk) {
        updateTask(task, { completedSteps: 1, message: `Using existing disk image ${path.basename(existingDisk)}` });
      } else {
        updateTask(task, { completedSteps: 0, message: `Creating ${diskGb}G ${diskFormat.toUpperCase()} disk...` });
        await createDiskImage(diskPath, diskFormat, diskGb);
      }

      const needsCloudSeed = isDesktopPreset || Boolean(body.cloudInitSeed) || /generic|cloudimg/i.test(path.basename(existingDisk || diskPath));
      const cloudUser = safeId(body.cloudInitUser || (isDesktopPreset ? 'debian' : 'moonvm'), isDesktopPreset ? 'debian' : 'moonvm');
      const cloudPass = (typeof body.cloudInitPass === 'string' && body.cloudInitPass.trim().length > 0)
        ? body.cloudInitPass.trim()
        : crypto.randomBytes(12).toString('base64url');
      const seedIsoPath = needsCloudSeed
        ? buildCloudInitSeedIso(id, name, cloudUser, cloudPass, isDesktopPreset, archStr)
        : null;
      if (seedIsoPath) {
        appendLog('INFO', `Created cloud-init seed ISO (${path.basename(seedIsoPath)}) for user '${cloudUser}' (per-VM password applied; not logged)${isDesktopPreset ? ' — first-boot Debian 12 XFCE4 desktop verification enabled' : ''}`, id);
      } else if (needsCloudSeed) {
        appendLog('WARN', 'cloud-init seed ISO skipped because xorriso/genisoimage/mkisofs is missing. Install xorriso via Dependencies.', id);
      }

      const vm = {
        id,
        name,
        osId: body.osId || null,
        osPreset: String(body.osPreset || 'Linux'),
        architecture: archStr,
        cpuCores: Math.max(1, Math.min(16, Number(body.cpuCores) || 2)),
        ramMb: Math.max(128, Math.min(16384, Number(body.ramMb) || (isDesktopPreset ? (isAmd64 ? 2048 : 1536) : 1024))),
        diskPath,
        overlayBackingFile: backingFile,
        diskFormat,
        diskGb,
        isoPath: body.isoPath && fs.existsSync(body.isoPath) ? body.isoPath : null,
        seedIsoPath,
        desktopPreset: isDesktopPreset,
        desktopStatus: isDesktopPreset ? (seedIsoPath ? 'PREPARING_FIRST_BOOT' : 'MISSING_XORRISO') : null,
        firmware: body.firmware === 'BIOS' ? 'BIOS' : 'UEFI',
        headless: Boolean(body.headless),
        audioEnabled: Boolean(body.audioEnabled),
        vncPort: allocatePort(5900, 'vncPort'),
        qmpPort: allocatePort(4444, 'qmpPort'),
        sshForwardPort: allocatePort(2222, 'sshForwardPort'),
        status: 'STOPPED',
        pid: null,
        createdAt: nowIso(),
        startedAt: null,
        logFile: path.join(DIRS.logs, `${safeId(id)}.log`),
      };
      state.vms.push(vm);
      saveState();
      broadcast({ type: 'vm', vm });
      updateTask(task, { completedSteps: 2, message: 'VM configured & disk ready', log: `Disk ready: ${diskPath}${backingFile ? ` (overlay -> ${backingFile})` : ''}` });

      if (body.autoStart) {
        await startVm(vm);
        updateTask(task, { status: 'COMPLETED', completedSteps: 3, progressPct: 100, message: `VM '${name}' running`, finishedAt: nowIso() });
      } else {
        updateTask(task, { status: 'COMPLETED', progressPct: 100, finishedAt: nowIso() });
      }
      return sendJson(res, 201, { vm, taskId: task.id });
    }

    if (req.method === 'POST' && p === '/api/vms/resize-disk') {
      const body = await readJsonBody(req);
      const vm = state.vms.find((v) => v.id === body.id);
      if (!vm) return sendJson(res, 404, { error: 'VM not found' });
      if (vm.pid && isPidAlive(vm.pid)) {
        return sendJson(res, 409, { error: 'Stop the VM before resizing its disk.' });
      }
      const newGb = Math.max(vm.diskGb + 1, Math.min(512, Number(body.diskGb) || (vm.diskGb + 4)));
      const qemuImg = whichBinary('qemu-img');
      if (!qemuImg) return sendJson(res, 500, { error: 'qemu-img missing' });
      runCommandQuick(qemuImg, ['resize', vm.diskPath, `${newGb}G`]);
      vm.diskGb = newGb;
      saveState();
      broadcast({ type: 'vm', vm });
      return sendJson(res, 200, { vm });
    }

    const vmStatusMatch = p.match(/^\/api\/vms\/([^/]+)\/status$/);
    if (req.method === 'GET' && vmStatusMatch) {
      syncVmLiveStates();
      const vm = state.vms.find((v) => v.id === vmStatusMatch[1]);
      if (!vm) return sendJson(res, 404, { error: 'VM not found' });
      return sendJson(res, 200, {
        id: vm.id,
        status: vm.status,
        pid: vm.pid,
        architecture: vm.architecture,
        diskPath: vm.diskPath,
        overlayBackingFile: vm.overlayBackingFile || null,
        cloudInitSeedAttached: Boolean(vm.seedIsoPath && fs.existsSync(vm.seedIsoPath)),
        desktopPreset: Boolean(vm.desktopPreset),
        desktopStatus: vm.desktopStatus || null,
        vncPort: vm.vncPort,
        sshForwardPort: vm.sshForwardPort,
      });
    }

    if (req.method === 'POST' && p === '/api/images/verify-checksum') {
      const body = await readJsonBody(req);
      const filePath = body.path ? path.resolve(String(body.path)) : '';
      if (!filePath || !isInsideRoot(filePath) || !fs.existsSync(filePath)) {
        return sendJson(res, 404, { error: 'Image file not found inside ~/MoonVM' });
      }
      const checksumUrl = String(body.checksumIndexUrl || 'https://cloud.debian.org/images/cloud/bookworm/latest/SHA512SUMS');
      const targetName = String(body.filename || path.basename(filePath));
      const sumsText = await fetchTextHttps(checksumUrl);
      const matchLine = sumsText.split('\n').find((l) => l.trim().endsWith(` ${targetName}`) || l.trim().endsWith(`*${targetName}`));
      if (!matchLine) return sendJson(res, 404, { error: `Checksum entry for ${targetName} not found` });
      const expected = matchLine.trim().split(/\s+/)[0].toLowerCase();
      const actual = await computeFileHash(filePath, 'sha512');
      const ok = actual === expected;
      return sendJson(res, 200, { ok, filename: targetName, expected, actual, algo: 'sha512' });
    }

    if (req.method === 'POST' && ['/api/vms/start', '/api/vms/stop', '/api/vms/pause', '/api/vms/resume', '/api/vms/restart', '/api/vms/delete', '/api/vms/eject-iso'].includes(p)) {
      const body = await readJsonBody(req);
      const vm = state.vms.find((v) => v.id === body.id);
      if (!vm) return sendJson(res, 404, { error: 'VM not found' });

      if (p === '/api/vms/start') {
        const started = await startVm(vm);
        return sendJson(res, 200, { vm: started });
      }
      if (p === '/api/vms/stop') {
        if (vm.pid && isPidAlive(vm.pid)) {
          process.kill(vm.pid, body.force ? 'SIGKILL' : 'SIGTERM');
          appendLog('INFO', `Sent ${body.force ? 'SIGKILL' : 'SIGTERM'} to PID ${vm.pid}`, vm.id);
        }
        vm.status = 'STOPPED';
        vm.pid = null;
        vm.startedAt = null;
        saveState();
        broadcast({ type: 'vm', vm });
        return sendJson(res, 200, { vm });
      }
      if (p === '/api/vms/pause') {
        await sendQmpCommand(vm.qmpPort, 'stop');
        vm.status = 'PAUSED';
        saveState();
        broadcast({ type: 'vm', vm });
        return sendJson(res, 200, { vm });
      }
      if (p === '/api/vms/resume') {
        await sendQmpCommand(vm.qmpPort, 'cont');
        vm.status = 'RUNNING';
        saveState();
        broadcast({ type: 'vm', vm });
        return sendJson(res, 200, { vm });
      }
      if (p === '/api/vms/restart') {
        await sendQmpCommand(vm.qmpPort, 'system_reset');
        return sendJson(res, 200, { vm });
      }
      if (p === '/api/vms/eject-iso') {
        vm.isoPath = null;
        saveState();
        broadcast({ type: 'vm', vm });
        return sendJson(res, 200, { vm });
      }
      if (p === '/api/vms/delete') {
        if (vm.pid && isPidAlive(vm.pid)) {
          return sendJson(res, 409, { error: 'Stop the VM before deleting it.' });
        }
        state.vms = state.vms.filter((v) => v.id !== vm.id);
        const isBaseImg = vm.diskPath && /\/base-[^/]+\.qcow2$/i.test(vm.diskPath);
        if (body.deleteDisk && vm.diskPath && !isBaseImg && isInsideRoot(vm.diskPath) && fs.existsSync(vm.diskPath)) {
          fs.unlinkSync(vm.diskPath);
        }
        if (vm.seedIsoPath && isInsideRoot(vm.seedIsoPath) && fs.existsSync(vm.seedIsoPath)) {
          try { fs.unlinkSync(vm.seedIsoPath); } catch { /* ignore */ }
        }
        saveState();
        return sendJson(res, 200, { deleted: vm.id });
      }
    }

    const consoleMatch = p.match(/^\/api\/vms\/([^/]+)\/console$/);
    if (req.method === 'GET' && consoleMatch) {
      const vm = state.vms.find((v) => v.id === consoleMatch[1]);
      if (!vm) return sendJson(res, 404, { error: 'VM not found' });
      return sendJson(res, 200, {
        id: vm.id,
        status: vm.status,
        pid: vm.pid,
        vncHost: '127.0.0.1',
        vncPort: vm.vncPort,
        vncDisplay: Math.max(0, vm.vncPort - 5900),
        qmpPort: vm.qmpPort,
        sshForwardPort: vm.sshForwardPort,
      });
    }

    const logsMatch = p.match(/^\/api\/vms\/([^/]+)\/logs$/);
    if (req.method === 'GET' && logsMatch) {
      const vm = state.vms.find((v) => v.id === logsMatch[1]);
      if (!vm) return sendJson(res, 404, { error: 'VM not found' });
      const text = vm.logFile && fs.existsSync(vm.logFile) ? fs.readFileSync(vm.logFile, 'utf8').slice(-16000) : '';
      return sendJson(res, 200, { id: vm.id, logs: text });
    }

    if (req.method === 'GET' && p === '/api/storage') {
      const listDir = (dir) => fs.existsSync(dir) ? fs.readdirSync(dir).filter((name) => {
        try { return !fs.statSync(path.join(dir, name)).isDirectory(); } catch { return false; }
      }).map((name) => {
        const full = path.join(dir, name);
        const st = fs.statSync(full);
        const inUseBy = state.vms.find((v) => v.diskPath === full || v.isoPath === full || v.overlayBackingFile === full)?.name || null;
        return { name, path: full, sizeBytes: st.size, modifiedAt: st.mtime.toISOString(), inUseBy };
      }) : [];
      const allDisks = [...listDir(DIRS.disks), ...listDir(DIRS.debian12)];
      return sendJson(res, 200, {
        root: ROOT_DIR,
        disks: allDisks,
        isos: listDir(DIRS.isos),
        snapshots: listDir(DIRS.snapshots),
        logs: listDir(DIRS.logs),
        tmp: listDir(DIRS.tmp),
      });
    }

    if (req.method === 'GET' && p === '/api/snapshots') {
      const vmId = urlObj.searchParams.get('vmId');
      const vm = state.vms.find((v) => v.id === vmId);
      if (!vm || !fs.existsSync(vm.diskPath)) return sendJson(res, 200, { snapshots: [] });
      const out = runCommandQuick(whichBinary('qemu-img') || 'qemu-img', ['snapshot', '-l', vm.diskPath]);
      return sendJson(res, 200, { vmId: vm.id, raw: out });
    }

    if (req.method === 'POST' && p === '/api/snapshots') {
      const body = await readJsonBody(req);
      const vm = state.vms.find((v) => v.id === body.vmId);
      if (!vm) return sendJson(res, 404, { error: 'VM not found' });
      const snapName = safeId(body.name, 'snap');
      const action = body.action === 'restore' ? '-a' : body.action === 'delete' ? '-d' : '-c';
      const qemuImg = whichBinary('qemu-img');
      if (!qemuImg) return sendJson(res, 500, { error: 'qemu-img missing' });
      runCommandQuick(qemuImg, ['snapshot', action, snapName, vm.diskPath]);
      return sendJson(res, 200, { ok: true, action: body.action || 'create', name: snapName });
    }

    if (req.method === 'GET' && p === '/api/network') {
      return sendJson(res, 200, {
        interfaces: os.networkInterfaces(),
        vmPorts: state.vms.map((v) => ({ id: v.id, name: v.name, vncPort: v.vncPort, qmpPort: v.qmpPort, sshForwardPort: v.sshForwardPort })),
      });
    }

    if (req.method === 'GET' && p === '/api/automation') {
      return sendJson(res, 200, { tasks: state.tasks, activities: state.activities });
    }

    if (req.method === 'POST' && p === '/api/automation/cancel') {
      const body = await readJsonBody(req);
      const dl = activeDownloads.get(body.taskId);
      if (dl) { dl.cancelled = true; dl.req?.destroy(); }
      return sendJson(res, 200, { ok: Boolean(dl) });
    }

    if (req.method === 'GET' && p === '/api/mirrors/list') {
      const targetUrl = urlObj.searchParams.get('url') || 'https://cdimage.debian.org/cdimage/cloud/';
      const data = await fetchMirrorDirectory(targetUrl);
      return sendJson(res, 200, data);
    }

    if (req.method === 'GET' && p === '/api/files/list') {
      const targetDir = resolveUserPath(urlObj.searchParams.get('path') || DIRS.shared);
      fs.mkdirSync(targetDir, { recursive: true });
      const items = fs.readdirSync(targetDir).map((name) => {
        const full = path.join(targetDir, name);
        const st = fs.statSync(full);
        return {
          name,
          path: full,
          isDirectory: st.isDirectory(),
          sizeBytes: st.size,
          modifiedMs: Math.round(st.mtimeMs),
        };
      }).sort((a, b) => Number(b.isDirectory) - Number(a.isDirectory) || a.name.localeCompare(b.name));
      return sendJson(res, 200, { dir: targetDir, files: items });
    }

    if (req.method === 'POST' && p === '/api/files/upload') {
      const destPath = resolveUserPath(urlObj.searchParams.get('path') || '');
      fs.mkdirSync(path.dirname(destPath), { recursive: true });
      const out = fs.createWriteStream(destPath);
      let total = 0;
      await new Promise((resolve, reject) => {
        req.on('data', (chunk) => { total += chunk.length; });
        req.pipe(out);
        out.on('finish', resolve);
        out.on('error', reject);
        req.on('error', reject);
      });
      appendLog('INFO', `Uploaded file (${total} bytes) -> ${destPath}`);
      return sendJson(res, 200, { ok: true, path: destPath, sizeBytes: total });
    }

    if (req.method === 'GET' && p === '/api/files/download') {
      const filePath = resolveUserPath(urlObj.searchParams.get('path') || '');
      if (!fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
        return sendJson(res, 404, { error: 'File not found' });
      }
      const stat = fs.statSync(filePath);
      res.writeHead(200, {
        'Content-Type': 'application/octet-stream',
        'Content-Length': stat.size,
        'Content-Disposition': `attachment; filename="${safeId(path.basename(filePath), 'file.bin')}"`,
      });
      fs.createReadStream(filePath).pipe(res);
      return;
    }

    if (req.method === 'POST' && p === '/api/system/audio') {
      const body = await readJsonBody(req);
      const enable = Boolean(body.enable);
      const pa = whichBinary('pulseaudio');
      if (!pa) {
        return sendJson(res, 400, { error: 'pulseaudio not installed. Run: pkg install pulseaudio' });
      }
      runCommandQuick(pa, ['--kill']);
      if (enable) {
        const args = [
          '--start',
          '--exit-idle-time=-1',
          '--load=module-null-sink sink_name=auto_null sink_properties=device.description=MoonVM_Speaker',
          '--load=module-native-protocol-tcp auth-ip-acl=127.0.0.1 auth-anonymous=1 port=4713',
          '--load=module-simple-protocol-tcp rate=44100 format=s16le channels=2 source=auto_null.monitor record=true port=4714 listen=127.0.0.1',
        ];
        spawn(pa, args, { detached: true, stdio: 'ignore' }).unref();
      }
      return sendJson(res, 200, { ok: true, enabled: enable, qemuPort: 4713, pcmStreamPort: 4714 });
    }

    function getLanIp() {
      const ifaces = os.networkInterfaces();
      for (const name of Object.keys(ifaces)) {
        for (const info of ifaces[name] || []) {
          if (info.family === 'IPv4' && !info.internal) return info.address;
        }
      }
      return '127.0.0.1';
    }

    function detectDeployType(repoDir) {
      if (fs.existsSync(path.join(repoDir, 'docker-compose.yml')) || fs.existsSync(path.join(repoDir, 'docker-compose.yaml')) || fs.existsSync(path.join(repoDir, 'compose.yml'))) {
        return 'DOCKER_COMPOSE';
      }
      if (fs.existsSync(path.join(repoDir, 'Dockerfile'))) return 'DOCKER';
      if (fs.existsSync(path.join(repoDir, 'package.json'))) return 'NODE';
      if (fs.existsSync(path.join(repoDir, 'requirements.txt')) || fs.existsSync(path.join(repoDir, 'app.py')) || fs.existsSync(path.join(repoDir, 'main.py'))) {
        return 'PYTHON';
      }
      return 'STATIC';
    }

    function detectDebianRootfsInstalled() {
      const candidates = [
        '/data/data/com.termux/files/usr/var/lib/proot-distro/installed-rootfs/debian',
        path.join(process.env.PREFIX || '', 'var/lib/proot-distro/installed-rootfs/debian'),
      ];
      return candidates.some((c) => c && c !== 'var/lib/proot-distro/installed-rootfs/debian' && fs.existsSync(c));
    }

    function resolveDeploySubPath(dep, relPath) {
      const base = path.resolve(dep.dir);
      const cleaned = String(relPath || '').replace(/^\/+/, '');
      const target = path.resolve(base, cleaned);
      if (target !== base && !target.startsWith(base + path.sep)) {
        throw new Error('Path escapes deployment workspace.');
      }
      return { base, target, relative: path.relative(base, target).replace(/\\/g, '/') };
    }

    function appendDeployLog(dep, line, source = 'SYSTEM', level = 'INFO') {
      const rawLines = String(line || '').replace(/\r/g, '').split('\n');
      for (const part of rawLines) {
        const text = part.trimEnd();
        if (!text) continue;
        const ts = nowIso().slice(11, 19);
        const clipped = text.slice(0, 400);
        const entry = `${ts} [${source}] ${clipped}`;
        dep.logs = [...(dep.logs || []).slice(-199), entry];
        dep.logEntries = [
          ...(dep.logEntries || []).slice(-199),
          { ts, source, level, message: clipped },
        ];
      }
      broadcast({ type: 'deploy', deploy: dep });
    }

    function stopDeployProcesses(depId) {
      const procs = runningDeploys.get(depId);
      if (!procs) return;
      if (procs.app && procs.app.pid && isPidAlive(procs.app.pid)) {
        try { process.kill(-procs.app.pid, 'SIGTERM'); } catch { try { process.kill(procs.app.pid, 'SIGTERM'); } catch { /* ignore */ } }
      }
      if (procs.tunnel && procs.tunnel.pid && isPidAlive(procs.tunnel.pid)) {
        try { process.kill(-procs.tunnel.pid, 'SIGTERM'); } catch { try { process.kill(procs.tunnel.pid, 'SIGTERM'); } catch { /* ignore */ } }
      }
      runningDeploys.delete(depId);
    }

    function syncDeployStates() {
      let dirty = false;
      for (const dep of (state.deploys || [])) {
        const procs = runningDeploys.get(dep.id);
        const appAlive = procs?.app?.pid ? isPidAlive(procs.app.pid) : false;
        const tunnelAlive = procs?.tunnel?.pid ? isPidAlive(procs.tunnel.pid) : false;
        if (dep.status === 'RUNNING' && !appAlive && dep.pid) {
          dep.status = 'STOPPED';
          dep.pid = null;
          dirty = true;
        }
        if (dep.tunnelStatus === 'RUNNING' && !tunnelAlive && dep.tunnelPid) {
          dep.tunnelStatus = 'STOPPED';
          dep.tunnelPid = null;
          dirty = true;
        }
      }
      if (dirty) saveState();
    }

    function parseCommandBlocksInput(body) {
      if (Array.isArray(body.commandBlocks) && body.commandBlocks.length > 0) {
        return body.commandBlocks.map((b, idx) => ({
          id: String(b.id || `blk_${idx + 1}`).slice(0, 48),
          title: String(b.title || `Command ${idx + 1}`).trim().slice(0, 60) || `Command ${idx + 1}`,
          script: String(b.script || '').replace(/\r\n/g, '\n').trim(),
          enabled: b.enabled !== false,
          kind: String(b.kind || 'CUSTOM').toUpperCase(),
        })).filter((b) => b.script.length > 0 && b.script.length <= 4000);
      }
      if (Array.isArray(body.commands)) {
        return body.commands
          .map((c) => String(c || '').replace(/\r\n/g, '\n').trim())
          .filter((c) => c.length > 0 && c.length <= 4000)
          .map((script, idx) => ({
            id: `blk_${idx + 1}`,
            title: `Command ${idx + 1}`,
            script,
            enabled: true,
            kind: 'CUSTOM',
          }));
      }
      return [];
    }

    function getDeploySshKeyPaths() {
      const priv = path.join(DIRS.config, 'deploy_root_ed25519');
      const pub = priv + '.pub';
      return { priv, pub };
    }

    function ensureDeploySshKeyPair(dep) {
      const { priv, pub } = getDeploySshKeyPaths();
      if (fs.existsSync(priv) && fs.existsSync(pub)) {
        return { priv, pubKey: fs.readFileSync(pub, 'utf8').trim() };
      }
      const keygen = whichBinary('ssh-keygen');
      if (!keygen) throw new Error('ssh-keygen not installed on Termux. Install openssh first.');
      appendDeployLog(dep, 'Generating dedicated root VM SSH keypair...', 'SYSTEM', 'INFO');
      execFileSync(keygen, ['-t', 'ed25519', '-N', '', '-f', priv, '-C', 'moonvm-deploy-root'], { stdio: 'ignore' });
      fs.chmodSync(priv, 0o600);
      return { priv, pubKey: fs.readFileSync(pub, 'utf8').trim() };
    }

    function findIsoTool() {
      return whichBinary('xorriso') || whichBinary('genisoimage') || whichBinary('mkisofs') || null;
    }

    function detectComposePublishedPort(repoDir) {
      const found = [];
      const composeCandidates = ['docker-compose.yml', 'docker-compose.yaml', 'compose.yml', 'compose.yaml'];
      for (const fn of composeCandidates) {
        const full = path.join(repoDir, fn);
        if (!fs.existsSync(full)) continue;
        try {
          const text = fs.readFileSync(full, 'utf8');
          const matches = text.matchAll(/["']?(?:127\.0\.0\.1:|0\.0\.0\.0:)?(\d{2,5})\s*:\s*(\d{2,5})(?:\/tcp)?["']?/g);
          for (const m of matches) {
            const hostPort = Number(m[1]);
            if (hostPort >= 80 && hostPort <= 65535 && !found.includes(hostPort)) {
              found.push(hostPort);
            }
          }
        } catch { /* ignore */ }
      }
      if (found.length === 0) {
        const df = path.join(repoDir, 'Dockerfile');
        if (fs.existsSync(df)) {
          try {
            const text = fs.readFileSync(df, 'utf8');
            for (const m of text.matchAll(/^\s*EXPOSE\s+(.+)$/gim)) {
              for (const tok of m[1].split(/\s+/)) {
                const p = Number(tok.replace(/\/(tcp|udp)$/i, ''));
                if (p >= 80 && p <= 65535 && !found.includes(p)) found.push(p);
              }
            }
          } catch { /* ignore */ }
        }
      }
      const preferred = [6080, 8080, 3000, 8000, 5000, 5173, 4173, 80];
      for (const p of preferred) {
        if (found.includes(p)) return p;
      }
      return found[0] || null;
    }

    function buildDeployRootSeedIso(vmId, pubKey, dep = null) {
      const seedDir = path.join(DIRS.tmp, `seed_deploy_${safeId(vmId)}`);
      fs.rmSync(seedDir, { recursive: true, force: true });
      fs.mkdirSync(seedDir, { recursive: true });
      const metaData = `instance-id: moonvm-deploy-${safeId(vmId)}\nlocal-hostname: moonvm-root\n`;
      const userData = [
        '#cloud-config',
        'disable_root: false',
        'disable_root_opts: ""',
        'ssh_pwauth: false',
        'package_update: false',
        'package_upgrade: false',
        'ssh_authorized_keys:',
        `  - "${pubKey.replace(/"/g, '')}"`,
        'write_files:',
        '  - path: /etc/ssh/sshd_config.d/99-moonvm-root.conf',
        '    permissions: "0644"',
        '    content: |',
        '      PermitRootLogin prohibit-password',
        '      PubkeyAuthentication yes',
        'runcmd:',
        '  - [ /bin/bash, -lc, "mkdir -p /root/.ssh /root/deploys && chmod 700 /root/.ssh" ]',
        `  - [ /bin/bash, -lc, "printf '%s\\n' '${pubKey.replace(/'/g, "'\\''")}' >> /root/.ssh/authorized_keys && sort -u -o /root/.ssh/authorized_keys /root/.ssh/authorized_keys && chmod 600 /root/.ssh/authorized_keys" ]`,
        '  - [ /bin/bash, -lc, "systemctl reload ssh || service ssh reload || systemctl restart ssh || true" ]',
        '  - [ /bin/bash, -lc, "echo READY > /var/lib/moonvm-ssh-ready" ]',
      ].join('\n') + '\n';
      fs.writeFileSync(path.join(seedDir, 'meta-data'), metaData, 'utf8');
      fs.writeFileSync(path.join(seedDir, 'user-data'), userData, 'utf8');
      const outIso = path.join(DIRS.config, `cidata_deploy_${safeId(vmId)}.iso`);
      try {
        return createNoCloudSeedIso(
          outIso,
          seedDir,
          { 'meta-data': metaData, 'user-data': userData },
          (m) => { if (dep) appendDeployLog(dep, m, 'SYSTEM', 'WARN'); else appendLog('WARN', m, vmId); },
          (m) => { if (dep) appendDeployLog(dep, m, 'SYSTEM', 'INFO'); else appendLog('INFO', m, vmId); }
        );
      } finally {
        try { fs.rmSync(seedDir, { recursive: true, force: true }); } catch { /* ignore */ }
      }
    }

    async function ensureTermuxCloudflared(dep) {
      let cfBin = whichBinary('cloudflared');
      if (cfBin) return cfBin;
      const isTermux = Boolean(process.env.TERMUX_VERSION) || fs.existsSync('/data/data/com.termux/files/usr');
      if (!isTermux) return null;
      const shellBin = whichBinary('bash') || whichBinary('sh') || '/bin/sh';
      appendDeployLog(dep, 'Installing cloudflared inside Termux for TryCloudflare tunnel...', 'TUNNEL', 'INFO');
      try {
        await runHostShellStream(dep, shellBin, ['-c', 'pkg install -y cloudflared'], 'TUNNEL');
      } catch {
        // Fallback: direct GitHub release download to ~/MoonVM/bin/cloudflared
        const cfArch = os.arch() === 'arm64' ? 'arm64' : 'amd64';
        const binDir = path.join(ROOT_DIR, 'bin');
        const dest = path.join(binDir, 'cloudflared');
        try {
          fs.mkdirSync(binDir, { recursive: true });
          const url = `https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-${cfArch}`;
          await runHostShellStream(dep, whichBinary('curl') || 'curl', ['-fL', '--retry', '2', '-o', dest, url], 'TUNNEL');
          fs.chmodSync(dest, 0o755);
        } catch (err) {
          appendDeployLog(dep, `Host cloudflared install failed (${err.message}); will try inside VM if available.`, 'TUNNEL', 'WARN');
        }
      }
      cfBin = whichBinary('cloudflared');
      return cfBin;
    }

    function runHostShellStream(dep, cmd, args, source = 'SYSTEM') {
      return new Promise((resolve, reject) => {
        const termuxBin = '/data/data/com.termux/files/usr/bin';
        const env = {
          ...process.env,
          PATH: fs.existsSync(termuxBin) && !(process.env.PATH || '').includes(termuxBin)
            ? `${termuxBin}:${process.env.PATH || '/usr/bin:/bin'}`
            : (process.env.PATH || '/usr/bin:/bin'),
        };
        const child = spawn(cmd, args, { env, stdio: ['ignore', 'pipe', 'pipe'] });
        child.stdout.on('data', (d) => appendDeployLog(dep, d.toString(), source, 'INFO'));
        child.stderr.on('data', (d) => appendDeployLog(dep, d.toString(), source, 'WARN'));
        child.on('error', reject);
        child.on('close', (code) => (code === 0 ? resolve() : reject(new Error(`${cmd} exited with code ${code}`))));
      });
    }

    async function ensureProotDebianRootfs(dep) {
      if (detectDebianRootfsInstalled()) return true;
      const isTermux = Boolean(process.env.TERMUX_VERSION) || fs.existsSync('/data/data/com.termux/files/usr');
      if (!isTermux) return false;
      dep.status = 'PROVISIONING';
      saveState();
      appendDeployLog(dep, 'Auto-creating Debian root environment inside Termux (proot-distro)...', 'SYSTEM', 'INFO');
      const script = [
        'set -e',
        'pkg update -y || true',
        'for p in git curl nodejs-lts python proot-distro openssh; do pkg install -y "$p" || echo "[WARN] pkg $p skipped"; done',
        'pkg install -y cloudflared 2>/dev/null || true',
        'if [ ! -d "$PREFIX/var/lib/proot-distro/installed-rootfs/debian" ]; then proot-distro install debian; fi',
        'proot-distro login debian -- /bin/bash -lc "apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y git curl ca-certificates nodejs npm python3 python3-pip"',
        'echo "[OK] Debian root environment ready."',
      ].join(' && ');
      await runHostShellStream(dep, '/bin/sh', ['-c', script], 'SYSTEM');
      return detectDebianRootfsInstalled();
    }

    function runVmSshScript(vm, script, dep, source = 'BUILD', secretToRedact = '') {
      return new Promise((resolve, reject) => {
        const sshBin = whichBinary('ssh');
        if (!sshBin) return reject(new Error('ssh client not installed on Termux.'));
        const { priv } = getDeploySshKeyPaths();
        if (!fs.existsSync(priv)) return reject(new Error('Deploy VM SSH key missing.'));
        const args = [
          '-i', priv,
          '-o', 'StrictHostKeyChecking=no',
          '-o', 'UserKnownHostsFile=/dev/null',
          '-o', 'ConnectTimeout=10',
          '-o', 'LogLevel=ERROR',
          '-p', String(vm.sshForwardPort),
          'root@127.0.0.1',
          script,
        ];
        const child = spawn(sshBin, args, { stdio: ['ignore', 'pipe', 'pipe'] });
        const redact = (s) => (secretToRedact ? String(s).replaceAll(secretToRedact, '[REDACTED]') : String(s));
        let buf = '';
        child.stdout.on('data', (d) => {
          const text = redact(d);
          if (buf.length < 48000) buf += text;
          if (dep) appendDeployLog(dep, text, source, 'INFO');
        });
        child.stderr.on('data', (d) => {
          const text = redact(d);
          if (buf.length < 48000) buf += text;
          if (dep) appendDeployLog(dep, text, source, 'WARN');
        });
        child.on('error', reject);
        child.on('close', (code) => {
          if (code === 0) resolve(buf);
          else reject(new Error(buf.slice(-400) || `VM SSH exited with code ${code}`));
        });
      });
    }

    function probeHttpStatus(url, timeoutMs = 6000) {
      return new Promise((resolve) => {
        try {
          const client = url.startsWith('https://') ? https : http;
          const req = client.get(url, { timeout: timeoutMs }, (res) => {
            res.resume();
            resolve(res.statusCode || 0);
          });
          req.on('timeout', () => { req.destroy(); resolve(0); });
          req.on('error', () => resolve(0));
        } catch {
          resolve(0);
        }
      });
    }

    function spawnVmSshForward(dep, vm, port) {
      const sshBin = whichBinary('ssh');
      const { priv } = getDeploySshKeyPaths();
      if (!sshBin || !fs.existsSync(priv)) return null;
      const args = [
        '-i', priv,
        '-o', 'StrictHostKeyChecking=no',
        '-o', 'UserKnownHostsFile=/dev/null',
        '-o', 'ExitOnForwardFailure=yes',
        '-o', 'ServerAliveInterval=20',
        '-o', 'ServerAliveCountMax=3',
        '-N',
        '-L', `0.0.0.0:${port}:127.0.0.1:${port}`,
        '-p', String(vm.sshForwardPort),
        'root@127.0.0.1',
      ];
      const fwd = spawn(sshBin, args, { detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
      fwd.stderr.on('data', (d) => {
        const msg = d.toString().trim();
        if (msg) appendDeployLog(dep, `[fwd:${port}] ${msg}`, 'TUNNEL', 'WARN');
      });
      fwd.on('close', (code) => {
        const entry = runningDeploys.get(dep.id);
        if (dep.status === 'RUNNING' && entry && entry.app === fwd && vm.pid && isPidAlive(vm.pid)) {
          appendDeployLog(dep, `[fwd:${port}] SSH forward exited (${code}); auto-reconnecting to prevent 502...`, 'TUNNEL', 'WARN');
          setTimeout(() => {
            const cur = runningDeploys.get(dep.id);
            if (dep.status === 'RUNNING' && cur && cur.app === fwd && vm.pid && isPidAlive(vm.pid)) {
              cur.app = spawnVmSshForward(dep, vm, port);
            }
          }, 2000);
        }
      });
      fwd.unref();
      return fwd;
    }

    async function ensureDeployRootQemuVm(dep) {
      syncVmLiveStates();
      const isTermux = Boolean(process.env.TERMUX_VERSION) || fs.existsSync('/data/data/com.termux/files/usr');
      const arch = os.arch() === 'arm64' ? 'aarch64' : 'x86_64';
      const debianArch = arch === 'aarch64' ? 'arm64' : 'amd64';
      dep.status = 'PROVISIONING';
      saveState();

      // Step 1: Ensure QEMU, qemu-img, xorriso, curl, openssh exist on Termux
      const needBins = ['qemu-img', 'curl', 'ssh', 'ssh-keygen'];
      const qemuBinName = arch === 'aarch64' ? 'qemu-system-aarch64' : 'qemu-system-x86_64';
      if (isTermux && (needBins.some((b) => !whichBinary(b)) || !whichBinary(qemuBinName))) {
        appendDeployLog(dep, 'Installing QEMU + openssh inside Termux...', 'SYSTEM', 'INFO');
        const qemuPkg = arch === 'aarch64' ? 'qemu-system-aarch64-headless' : 'qemu-system-x86-64-headless';
        const shellBin = whichBinary('bash') || whichBinary('sh') || '/bin/sh';
        await runHostShellStream(
          dep,
          shellBin,
          ['-c', `pkg update -y || true; pkg install -y qemu-utils qemu-common ${qemuPkg} xorriso curl openssh cloudflared || pkg install -y qemu-utils qemu-common ${qemuPkg} curl openssh`],
          'SYSTEM'
        );
      }
      if (!findQemuBinary(arch) || !whichBinary('qemu-img')) {
        throw new Error(`Missing QEMU/qemu-img for ${arch}. Cannot create real Docker root VM.`);
      }
      // Ensure UEFI firmware exists on ARM64 (required to boot debian-12-generic-arm64.qcow2)
      if (arch === 'aarch64' && !findUefiFirmware(arch)) {
        const fwDest = path.join(DIRS.config, 'edk2-aarch64-code.fd');
        appendDeployLog(dep, 'Downloading ARM64 UEFI firmware (edk2-aarch64-code.fd)...', 'SYSTEM', 'INFO');
        fs.mkdirSync(DIRS.config, { recursive: true });
        await runHostShellStream(
          dep,
          whichBinary('curl') || 'curl',
          ['-fL', '--retry', '3', '-o', fwDest, 'https://github.com/qemu/qemu/raw/master/pc-bios/edk2-aarch64-code.fd'],
          'SYSTEM'
        );
      }

      // Step 2: Generate dedicated SSH keypair (zero hardcoded password)
      const { pubKey } = ensureDeploySshKeyPair(dep);

      // Step 3: Reuse or create 'moonvm-deploy-root' VM
      let vm = state.vms.find((v) => v.id === 'vm_deploy_root' || v.name === 'moonvm-deploy-root');
      if (!vm) {
        const basePath = path.join(DIRS.debian12, `base-debian12-${debianArch}-deploy.qcow2`);
        if (!fs.existsSync(basePath)) {
          const imgUrl = `https://cloud.debian.org/images/cloud/bookworm/latest/debian-12-generic-${debianArch}.qcow2`;
          appendDeployLog(dep, `Downloading official Debian 12 Cloud image (${debianArch})...`, 'SYSTEM', 'INFO');
          fs.mkdirSync(DIRS.debian12, { recursive: true });
          const partPath = basePath + '.part';
          await runHostShellStream(dep, whichBinary('curl'), ['-fL', '--retry', '3', '-o', partPath, imgUrl], 'SYSTEM');
          fs.renameSync(partPath, basePath);
          appendDeployLog(dep, 'Debian 12 Cloud image downloaded.', 'SYSTEM', 'INFO');
        }
        const overlayPath = path.join(DIRS.debian12, 'moonvm-deploy-root.qcow2');
        if (!fs.existsSync(overlayPath)) {
          appendDeployLog(dep, 'Creating 20G QCOW2 overlay disk for Docker root VM...', 'SYSTEM', 'INFO');
          await createOverlayDisk(basePath, overlayPath, 20);
        }
        const seedIsoPath = buildDeployRootSeedIso('vm_deploy_root', pubKey, dep);
        const availMb = Math.round(os.freemem() / 1048576);
        const ramMb = Math.max(1024, Math.min(3072, Math.floor(availMb * 0.55) || 1536));
        vm = {
          id: 'vm_deploy_root',
          name: 'moonvm-deploy-root',
          osId: `debian-12-deploy-${debianArch}`,
          osPreset: 'Debian 12 Root (Docker)',
          architecture: arch,
          cpuCores: Math.max(1, Math.min(4, os.cpus().length - 1 || 2)),
          ramMb,
          diskPath: overlayPath,
          overlayBackingFile: basePath,
          diskFormat: 'qcow2',
          diskGb: 20,
          isoPath: null,
          seedIsoPath,
          desktopPreset: false,
          desktopStatus: null,
          firmware: 'UEFI',
          headless: true,
          audioEnabled: false,
          vncPort: allocatePort(5900, 'vncPort'),
          qmpPort: allocatePort(4444, 'qmpPort'),
          sshForwardPort: allocatePort(2222, 'sshForwardPort'),
          status: 'STOPPED',
          pid: null,
          createdAt: nowIso(),
          startedAt: null,
          logFile: path.join(DIRS.logs, 'vm_deploy_root.log'),
        };
        state.vms.push(vm);
        saveState();
        broadcast({ type: 'vm', vm });
      }

      // Rebuild lightweight seed ISO if VM was created by an older server version or never succeeded SSH
      if (vm && !vm.deploySeedV24) {
        appendDeployLog(dep, 'Updating Debian 12 seed ISO for fast root SSH boot (v2.4)...', 'SYSTEM', 'INFO');
        if (vm.pid && isPidAlive(vm.pid)) {
          try { process.kill(vm.pid, 'SIGTERM'); } catch { /* ignore */ }
          await new Promise((r) => setTimeout(r, 1000));
          vm.pid = null;
        }
        vm.seedIsoPath = buildDeployRootSeedIso('vm_deploy_root', pubKey, dep);
        vm.deploySeedV24 = true;
        saveState();
      }

      if (!vm.pid || !isPidAlive(vm.pid)) {
        appendDeployLog(dep, `Booting real Debian 12 root VM (${vm.ramMb} MB RAM, SSH :${vm.sshForwardPort})...`, 'SYSTEM', 'INFO');
        await startVm(vm);
      }

      // Step 4: Wait for SSH with live boot progress & fast crash detection
      appendDeployLog(dep, `Waiting for root SSH on 127.0.0.1:${vm.sshForwardPort}...`, 'SYSTEM', 'INFO');
      const bootStart = Date.now();
      let lastLogLine = '';
      let sshReady = false;
      for (let i = 0; i < 45; i++) {
        if (!vm.pid || !isPidAlive(vm.pid)) {
          const logTail = vm.logFile && fs.existsSync(vm.logFile) ? fs.readFileSync(vm.logFile, 'utf8').slice(-400).trim() : '';
          throw new Error(`QEMU Debian 12 VM exited unexpectedly during boot. ${logTail}`);
        }
        try {
          await runVmSshScript(vm, 'id -u', null, 'SYSTEM');
          sshReady = true;
          break;
        } catch {
          const elapsed = Math.round((Date.now() - bootStart) / 1000);
          if (i > 0 && i % 3 === 0) {
            let tailHint = '';
            try {
              if (vm.logFile && fs.existsSync(vm.logFile)) {
                const lines = fs.readFileSync(vm.logFile, 'utf8').replace(/\x1b\[[0-9;]*[a-zA-Z]/g, '').split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
                const latest = lines[lines.length - 1] || '';
                if (latest && latest !== lastLogLine) {
                  lastLogLine = latest;
                  tailHint = ` | console: ${latest.slice(0, 90)}`;
                }
              }
            } catch { /* ignore */ }
            appendDeployLog(dep, `Still booting Debian 12 VM (${elapsed}s elapsed)...${tailHint}`, 'SYSTEM', 'INFO');
          }
          await new Promise((r) => setTimeout(r, 3000));
        }
      }
      if (!sshReady) {
        const logTail = vm.logFile && fs.existsSync(vm.logFile)
          ? fs.readFileSync(vm.logFile, 'utf8').replace(/\x1b\[[0-9;]*[a-zA-Z]/g, '').slice(-350).trim()
          : '';
        throw new Error(`Timed out waiting for root SSH in Debian 12 VM (check ~/MoonVM/logs/vm_deploy_root.log). ${logTail}`);
      }
      appendDeployLog(dep, 'Connected to real root Debian 12 VM! Checking Docker daemon...', 'SYSTEM', 'INFO');
      await runVmSshScript(
        vm,
        'if ! command -v docker >/dev/null 2>&1; then apt-get update -y && DEBIAN_FRONTEND=noninteractive apt-get install -y docker.io git curl ca-certificates; fi; if ! command -v docker-compose >/dev/null 2>&1; then DEBIAN_FRONTEND=noninteractive apt-get install -y docker-compose-v2 || DEBIAN_FRONTEND=noninteractive apt-get install -y docker-compose || true; fi; service docker start || systemctl start docker || true; docker --version',
        dep,
        'SYSTEM'
      );
      dep.vmId = vm.id;
      dep.effectiveRuntime = 'QEMU_DEBIAN_ROOT';
      saveState();
      return vm;
    }

    function buildShellInvocation(dep, script, useCwd) {
      const isRootUid = typeof process.getuid === 'function' ? process.getuid() === 0 : false;
      const sudoBin = whichBinary('sudo');
      const pdBin = whichBinary('proot-distro');
      const useProot = dep.effectiveRuntime === 'PROOT_DEBIAN_ROOT' && Boolean(pdBin) && detectDebianRootfsInstalled();
      if (useProot) {
        const safeCwd = String(useCwd || dep.dir).replace(/'/g, "'\\''");
        const wrapped = `cd '${safeCwd}' && ${script}`;
        return { cmd: pdBin, args: ['login', 'debian', '--', '/bin/bash', '-lc', wrapped], env: process.env, proot: true };
      }
      const needsSudo = Boolean(dep.runAsRoot) && !isRootUid && Boolean(sudoBin);
      if (needsSudo) {
        return { cmd: sudoBin, args: ['-n', '/bin/sh', '-c', script], env: process.env, proot: false };
      }
      return { cmd: '/bin/sh', args: ['-c', script], env: process.env, proot: false };
    }

    function spawnDeployScript(dep, script, cwd, env, source, secretToRedact = '') {
      return new Promise((resolve, reject) => {
        const inv = buildShellInvocation(dep, script, cwd);
        const child = spawn(inv.cmd, inv.args, { cwd: inv.proot ? undefined : cwd, env: { ...inv.env, ...env }, stdio: ['ignore', 'pipe', 'pipe'] });
        const redact = (s) => (secretToRedact ? String(s).replaceAll(secretToRedact, '[REDACTED]') : String(s));
        child.stdout.on('data', (d) => appendDeployLog(dep, redact(d), source, 'INFO'));
        child.stderr.on('data', (d) => appendDeployLog(dep, redact(d), source, 'WARN'));
        child.on('error', reject);
        child.on('close', (code) => (code === 0 ? resolve() : reject(new Error(`${source} exited with code ${code}`))));
      });
    }

    function launchExposure(dep, procEntry, port, cfToken, dockerBin, cfBin, vm = null) {
      const mode = dep.tunnelMode;
      const redact = (s) => (cfToken ? String(s).replaceAll(cfToken, '[REDACTED]') : String(s));
      if (mode === 'TRY_CLOUDFLARE') {
        let verifiedUrl = '';
        const verifyLiveTunnel = async (url) => {
          if (verifiedUrl === url) return;
          verifiedUrl = url;
          await new Promise((r) => setTimeout(r, 2500));
          let code = await probeHttpStatus(url, 10000);
          if (code >= 200 && code < 500) {
            appendDeployLog(dep, `[OK] TryCloudflare verified live (HTTP ${code}): ${url}`, 'TUNNEL', 'INFO');
            return;
          }
          if (code === 502 || code === 530 || code === 0) {
            const localCode = await probeHttpStatus(`http://127.0.0.1:${port}`, 5000);
            appendDeployLog(dep, `[WARN] TryCloudflare returned HTTP ${code || 'ERR'} (local 127.0.0.1:${port} HTTP=${localCode || 'REFUSED'}). Re-checking...`, 'TUNNEL', 'WARN');
            if (localCode === 0 && vm && vm.pid && isPidAlive(vm.pid)) {
              const cur = runningDeploys.get(dep.id);
              if (cur) {
                try { cur.app?.kill?.('SIGTERM'); } catch { /* ignore */ }
                cur.app = spawnVmSshForward(dep, vm, port);
                appendDeployLog(dep, `Restarted SSH forward for :${port} to clear 502 Bad Gateway.`, 'TUNNEL', 'INFO');
              }
            }
            await new Promise((r) => setTimeout(r, 5000));
            code = await probeHttpStatus(url, 10000);
            if (code >= 200 && code < 500) {
              appendDeployLog(dep, `[OK] TryCloudflare recovered (HTTP ${code}): ${url}`, 'TUNNEL', 'INFO');
            } else {
              appendDeployLog(dep, `[WARN] TryCloudflare still returned HTTP ${code || 'ERR'}. Check app logs & port :${port} (Docker containers needing /dev/kvm cannot boot nested Windows under TCG).`, 'TUNNEL', 'WARN');
            }
          }
        };
        const scanUrl = (d) => {
          const s = d.toString();
          const m = s.match(/https:\/\/[a-z0-9-]+\.trycloudflare\.com/i);
          if (m && dep.publicUrl !== m[0]) {
            dep.publicUrl = m[0];
            dep.tunnelStatus = 'RUNNING';
            appendDeployLog(dep, `[OK] TryCloudflare URL assigned: ${m[0]} — verifying HTTP...`, 'TUNNEL', 'INFO');
            saveState();
            broadcast({ type: 'deploy', deploy: dep });
            verifyLiveTunnel(m[0]).catch(() => {});
          }
          appendDeployLog(dep, s, 'TUNNEL', 'INFO');
        };
        if (cfBin) {
          const tProc = spawn(cfBin, ['tunnel', '--no-autoupdate', '--url', `http://127.0.0.1:${port}`], { detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
          procEntry.tunnel = tProc;
          dep.tunnelPid = tProc.pid;
          dep.tunnelStatus = 'STARTING';
          tProc.stdout?.on('data', scanUrl);
          tProc.stderr?.on('data', scanUrl);
          tProc.unref();
          appendDeployLog(dep, `Starting TryCloudflare quick tunnel for 127.0.0.1:${port}...`, 'TUNNEL', 'INFO');
          return;
        }
        // Fallback: run cloudflared directly inside the Debian 12 root VM over SSH
        if (vm && vm.pid && isPidAlive(vm.pid)) {
          const sshBin = whichBinary('ssh');
          const { priv } = getDeploySshKeyPaths();
          if (sshBin && fs.existsSync(priv)) {
            const remoteCmd = `ARCH=$(uname -m); CF_ARCH=arm64; [ "$ARCH" = "x86_64" ] && CF_ARCH=amd64; if ! command -v cloudflared >/dev/null 2>&1; then curl -fsSL https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-$CF_ARCH -o /usr/local/bin/cloudflared && chmod +x /usr/local/bin/cloudflared; fi; exec cloudflared tunnel --no-autoupdate --url http://127.0.0.1:${port}`;
            const tProc = spawn(sshBin, ['-i', priv, '-o', 'StrictHostKeyChecking=no', '-o', 'UserKnownHostsFile=/dev/null', '-o', 'LogLevel=ERROR', '-p', String(vm.sshForwardPort), 'root@127.0.0.1', remoteCmd], { detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
            procEntry.tunnel = tProc;
            dep.tunnelPid = tProc.pid;
            dep.tunnelStatus = 'STARTING';
            tProc.stdout?.on('data', scanUrl);
            tProc.stderr?.on('data', scanUrl);
            tProc.unref();
            appendDeployLog(dep, `Starting TryCloudflare tunnel inside Debian 12 root VM for :${port}...`, 'TUNNEL', 'INFO');
            return;
          }
        }
        dep.tunnelStatus = 'ERROR';
        appendDeployLog(dep, 'cloudflared not found on host or VM. Connect SSH & install cloudflared.', 'TUNNEL', 'ERROR');
        return;
      } else if (mode === 'CLOUDFLARE_TOKEN') {
        if (!cfToken) {
          dep.tunnelStatus = 'ERROR';
          appendDeployLog(dep, 'Cloudflare token missing for this session. Re-enter token to start tunnel.', 'TUNNEL', 'ERROR');
          return;
        }
        let tProc = null;
        if (dockerBin) {
          appendDeployLog(dep, 'Launching Docker: cloudflare/cloudflared:latest tunnel --no-autoupdate run --token [REDACTED]', 'TUNNEL', 'INFO');
          tProc = spawn(dockerBin, ['run', '--rm', '--network', 'host', 'cloudflare/cloudflared:latest', 'tunnel', '--no-autoupdate', 'run', '--token', cfToken], { detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        } else if (cfBin) {
          appendDeployLog(dep, 'Launching cloudflared tunnel --no-autoupdate run --token [REDACTED]', 'TUNNEL', 'INFO');
          tProc = spawn(cfBin, ['tunnel', '--no-autoupdate', 'run', '--token', cfToken], { detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        } else {
          dep.tunnelStatus = 'ERROR';
          appendDeployLog(dep, 'Neither docker nor cloudflared is installed for Cloudflare Tunnel.', 'TUNNEL', 'ERROR');
        }
        if (tProc) {
          procEntry.tunnel = tProc;
          dep.tunnelPid = tProc.pid;
          dep.tunnelStatus = 'RUNNING';
          tProc.stdout?.on('data', (d) => appendDeployLog(dep, redact(d), 'TUNNEL', 'INFO'));
          tProc.stderr?.on('data', (d) => appendDeployLog(dep, redact(d), 'TUNNEL', 'INFO'));
          tProc.unref();
        }
      } else if (mode === 'CUSTOM_UP' && dep.customUpScript && dep.customUpScript.trim()) {
        appendDeployLog(dep, `Starting custom up command block:\n${redact(dep.customUpScript)}`, 'TUNNEL', 'INFO');
        const inv = buildShellInvocation(dep, dep.customUpScript.replace(/\$PORT/g, String(port)), dep.dir);
        const tProc = spawn(inv.cmd, inv.args, { cwd: inv.proot ? undefined : dep.dir, env: { ...inv.env, PORT: String(port) }, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        procEntry.tunnel = tProc;
        dep.tunnelPid = tProc.pid;
        dep.tunnelStatus = 'RUNNING';
        const scanUrl = (d) => {
          const s = redact(d);
          const m = s.match(/https:\/\/[a-z0-9-]+\.trycloudflare\.com/i);
          if (m && dep.publicUrl !== m[0]) {
            dep.publicUrl = m[0];
            saveState();
          }
          appendDeployLog(dep, s, 'TUNNEL', 'INFO');
        };
        tProc.stdout?.on('data', scanUrl);
        tProc.stderr?.on('data', scanUrl);
        tProc.unref();
      } else {
        dep.tunnelStatus = 'OFF';
      }
    }

    async function launchDeployRuntime(dep, cfToken = '', runBlocks = true) {
      const dockerBin = whichBinary('docker');
      const cfBin = whichBinary('cloudflared');
      const port = Number(dep.port) || 8080;
      const repoDir = dep.dir;
      const repoName = safeId(dep.name, 'site');
      const env = { ...process.env, PORT: String(port), HOST: '0.0.0.0' };
      const redact = (s) => (cfToken ? String(s).replaceAll(cfToken, '[REDACTED]') : String(s));
      const finalType = dep.type;

      // Real kernel-root Docker path inside Termux-spawned Debian 12 QEMU VM
      if ((finalType === 'DOCKER' || finalType === 'DOCKER_COMPOSE') && !dockerBin) {
        const vm = await ensureDeployRootQemuVm(dep);
        const vmDir = `/root/deploys/${safeId(dep.id)}`;
        const branchFlag = dep.branch && dep.branch !== 'default' ? `-b '${dep.branch.replace(/'/g, "'\\''")}'` : '';
        appendDeployLog(dep, `Cloning ${dep.repoUrl} inside real Debian 12 root VM (${vmDir})...`, 'BUILD', 'INFO');
        await runVmSshScript(
          vm,
          `mkdir -p /root/deploys && if [ ! -d '${vmDir}/.git' ]; then git clone --depth 1 ${branchFlag} '${dep.repoUrl.replace(/'/g, "'\\''")}' '${vmDir}'; else cd '${vmDir}' && git pull --ff-only || true; fi`,
          dep,
          'BUILD'
        );
        dep.vmProjectDir = vmDir;
        if (runBlocks) {
          const blocks = (dep.commandBlocks || []).filter((b) => b.enabled !== false && b.script && b.script.trim());
          for (const blk of blocks) {
            if (blk.kind === 'EXPOSE' && dep.tunnelMode === 'CUSTOM_UP') continue;
            dep.status = blk.kind === 'BUILD' ? 'BUILDING' : 'INSTALLING';
            saveState();
            appendDeployLog(dep, `▶ [VM root] ${blk.title}\n${redact(blk.script)}`, 'BUILD', 'INFO');
            await runVmSshScript(vm, `cd '${vmDir}' && ${blk.script}`, dep, 'BUILD', cfToken);
          }
        }
        const tag = `moonvm-${safeId(repoName).toLowerCase()}`;
        dep.status = 'BUILDING';
        saveState();
        if (finalType === 'DOCKER_COMPOSE') {
          appendDeployLog(dep, `[VM root] $ docker compose up -d --build`, 'BUILD', 'INFO');
          await runVmSshScript(vm, `cd '${vmDir}' && (docker compose up -d --build || docker-compose up -d --build)`, dep, 'BUILD');
        } else {
          appendDeployLog(dep, `[VM root] $ docker build -t ${tag} .`, 'BUILD', 'INFO');
          await runVmSshScript(vm, `cd '${vmDir}' && docker build -t '${tag}' . && (docker rm -f '${tag}' 2>/dev/null || true) && docker run -d --restart unless-stopped --name '${tag}' -p ${port}:${port} -e PORT=${port} '${tag}'`, dep, 'BUILD');
        }
        // Check container health immediately (catch exited/crashed containers and /dev/kvm errors honestly)
        try {
          const psAll = await runVmSshScript(vm, `docker ps -a --format '{{.Names}} | {{.Status}} | {{.Ports}}'`, null, 'BUILD');
          if (psAll.trim()) appendDeployLog(dep, `Containers:\n${psAll.trim()}`, 'RUNTIME', 'INFO');
          const logsTail = await runVmSshScript(vm, `docker logs --tail 25 '${tag}' 2>&1 || true`, null, 'RUNTIME');
          if (/\/dev\/kvm/i.test(logsTail) || /kvm.*not (found|available)/i.test(logsTail)) {
            appendDeployLog(dep, '[WARN] Container references /dev/kvm — nested KVM is unavailable inside Termux QEMU (TCG).', 'RUNTIME', 'WARN');
          }
        } catch { /* ignore */ }
        // Detect actual published web port inside VM (e.g. 8006, 6080, 3000, 8080)
        let activePort = port;
        try {
          const psPorts = await runVmSshScript(vm, `docker ps --format '{{.Ports}}'`, null, 'BUILD');
          const mapped = [];
          for (const m of psPorts.matchAll(/(?:0\.0\.0\.0|127\.0\.0\.1|\[::\]):(\d{2,5})->/g)) {
            const pNum = Number(m[1]);
            if (pNum >= 80 && pNum <= 65535 && !mapped.includes(pNum)) mapped.push(pNum);
          }
          if (mapped.length > 0 && !mapped.includes(activePort)) {
            const preferred = [8006, 6080, 8080, 3000, 8000, 5000, 5173, 80];
            activePort = preferred.find((p) => mapped.includes(p)) || mapped[0];
            appendDeployLog(dep, `Auto-switched exposed port from :${port} to live Docker port :${activePort}`, 'SYSTEM', 'INFO');
          }
        } catch { /* keep configured port */ }
        dep.port = activePort;
        dep.localUrl = `http://127.0.0.1:${activePort}`;
        dep.lanUrl = `http://${getLanIp()}:${activePort}`;
        const fwdProc = spawnVmSshForward(dep, vm, activePort);
        // Wait for container HTTP response through SSH forward before starting TryCloudflare (prevents 502 Bad Gateway)
        appendDeployLog(dep, `Waiting for HTTP readiness on ${dep.localUrl} (anti-502 probe)...`, 'RUNTIME', 'INFO');
        let localHttp = 0;
        for (let i = 0; i < 20; i++) {
          localHttp = await probeHttpStatus(dep.localUrl, 3000);
          if (localHttp >= 200 && localHttp < 500) break;
          await new Promise((r) => setTimeout(r, 2500));
        }
        if (localHttp >= 200 && localHttp < 500) {
          appendDeployLog(dep, `[OK] Local endpoint responding (HTTP ${localHttp}) on :${activePort}`, 'RUNTIME', 'INFO');
        } else {
          appendDeployLog(dep, `[WARN] Local port :${activePort} not yet returning HTTP (last=${localHttp || 'REFUSED'}). Starting tunnel anyway and will keep monitoring.`, 'RUNTIME', 'WARN');
        }
        dep.pid = fwdProc?.pid || vm.pid;
        dep.status = 'RUNNING';
        dep.error = null;
        dep.startedAt = nowIso();
        const procEntry = { app: fwdProc, tunnel: null };
        runningDeploys.set(dep.id, procEntry);
        appendDeployLog(dep, `[OK] Docker container active inside real root Debian 12 VM → ${dep.localUrl} (LAN: ${dep.lanUrl})`, 'RUNTIME', 'INFO');
        let resolvedCf = cfBin;
        if (dep.tunnelMode === 'TRY_CLOUDFLARE' && !resolvedCf) {
          resolvedCf = await ensureTermuxCloudflared(dep);
        }
        launchExposure(dep, procEntry, activePort, cfToken, null, resolvedCf, vm);
        saveState();
        broadcast({ type: 'deploy', deploy: dep });
        return;
      }

      // Fast Debian proot-distro auto-bootstrap for Node / Python / Static on Termux
      if (dep.runtimeMode !== 'QEMU_DEBIAN_ROOT' && !detectDebianRootfsInstalled() && (finalType === 'NODE' || finalType === 'PYTHON')) {
        const installed = await ensureProotDebianRootfs(dep);
        if (installed) {
          dep.effectiveRuntime = 'PROOT_DEBIAN_ROOT';
          saveState();
        }
      }

      // Execute enabled command blocks verbatim (preserving multi-line scripts)
      if (runBlocks) {
        const blocks = (dep.commandBlocks || []).filter((b) => b.enabled !== false && b.script && b.script.trim());
        for (const blk of blocks) {
          if (blk.kind === 'EXPOSE' && dep.tunnelMode === 'CUSTOM_UP') continue; // run as background tunnel
          dep.status = blk.kind === 'BUILD' ? 'BUILDING' : 'INSTALLING';
          saveState();
          appendDeployLog(dep, `▶ ${blk.title}\n${redact(blk.script)}`, 'BUILD', 'INFO');
          await spawnDeployScript(dep, blk.script, repoDir, env, 'BUILD', cfToken);
        }
      }

      let appProc = null;
      if (finalType === 'STATIC') {
        const staticCode = `const http=require('http'),fs=require('fs'),path=require('path');const root=process.argv[1],port=Number(process.argv[2]);const m={'.html':'text/html','.js':'application/javascript','.css':'text/css','.json':'application/json','.png':'image/png','.jpg':'image/jpeg','.svg':'image/svg+xml','.ico':'image/x-icon'};http.createServer((q,r)=>{let u=(q.url||'/').split('?')[0];if(u==='/')u='/index.html';let f=path.join(root,path.normalize(u).replace(/^(\\.\\.[\\/\\\\])+/,''));if(!fs.existsSync(f)||fs.statSync(f).isDirectory())f=path.join(root,'index.html');if(!fs.existsSync(f)){r.writeHead(404);return r.end('Not found');}r.writeHead(200,{'Content-Type':m[path.extname(f)]||'application/octet-stream'});fs.createReadStream(f).pipe(r);}).listen(port,'0.0.0.0',()=>console.log('Static server listening on :'+port));`;
        appProc = spawn(process.execPath, ['-e', staticCode, repoDir, String(port)], { cwd: repoDir, env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
      } else if (finalType === 'NODE') {
        const npmBin = whichBinary('npm');
        const hasBlocks = (dep.commandBlocks || []).some((b) => b.enabled !== false && /npm\s+(ci|install)/i.test(b.script));
        if (dep.effectiveRuntime === 'PROOT_DEBIAN_ROOT' && detectDebianRootfsInstalled()) {
          if (runBlocks && !hasBlocks && fs.existsSync(path.join(repoDir, 'package.json'))) {
            appendDeployLog(dep, 'Installing Node.js packages inside Debian root...', 'BUILD', 'INFO');
            await spawnDeployScript(dep, 'npm install --no-audit --no-fund', repoDir, env, 'BUILD');
          }
          const inv = buildShellInvocation(dep, `PORT=${port} HOST=0.0.0.0 npm start`, repoDir);
          appProc = spawn(inv.cmd, inv.args, { env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        } else {
          if (!npmBin) throw new Error('npm is not installed (auto-provisioning failed; check Termux network).');
          if (runBlocks && !hasBlocks && fs.existsSync(path.join(repoDir, 'package.json'))) {
            appendDeployLog(dep, '$ npm install --no-audit --no-fund', 'BUILD', 'INFO');
            await spawnDeployScript(dep, 'npm install --no-audit --no-fund', repoDir, env, 'BUILD');
          }
          appProc = spawn(npmBin, ['start'], { cwd: repoDir, env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        }
      } else if (finalType === 'PYTHON') {
        const hasPipBlock = (dep.commandBlocks || []).some((b) => b.enabled !== false && /pip3?\s+install/i.test(b.script));
        const entry = fs.existsSync(path.join(repoDir, 'app.py')) ? 'app.py' : fs.existsSync(path.join(repoDir, 'main.py')) ? 'main.py' : `-m http.server ${port}`;
        if (dep.effectiveRuntime === 'PROOT_DEBIAN_ROOT' && detectDebianRootfsInstalled()) {
          if (runBlocks && !hasPipBlock && fs.existsSync(path.join(repoDir, 'requirements.txt'))) {
            appendDeployLog(dep, 'Installing Python requirements inside Debian root...', 'BUILD', 'INFO');
            await spawnDeployScript(dep, 'pip3 install --break-system-packages -r requirements.txt || pip3 install -r requirements.txt', repoDir, env, 'BUILD');
          }
          const inv = buildShellInvocation(dep, `PORT=${port} HOST=0.0.0.0 python3 ${entry}`, repoDir);
          appProc = spawn(inv.cmd, inv.args, { env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        } else {
          const pyBin = whichBinary('python3') || whichBinary('python');
          if (!pyBin) throw new Error('python3 is not installed (auto-provisioning failed; check Termux network).');
          if (runBlocks && !hasPipBlock && fs.existsSync(path.join(repoDir, 'requirements.txt'))) {
            appendDeployLog(dep, '$ python3 -m pip install -r requirements.txt', 'BUILD', 'INFO');
            await spawnDeployScript(dep, `${pyBin} -m pip install -r requirements.txt`, repoDir, env, 'BUILD');
          }
          appProc = spawn(pyBin, entry.startsWith('-m') ? ['-m', 'http.server', String(port)] : [entry], { cwd: repoDir, env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        }
      } else if (finalType === 'DOCKER' || finalType === 'DOCKER_COMPOSE') {
        if (finalType === 'DOCKER_COMPOSE') {
          appProc = spawn(dockerBin, ['compose', 'up', '--build'], { cwd: repoDir, env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        } else {
          const tag = `moonvm-${safeId(repoName).toLowerCase()}`;
          dep.status = 'BUILDING';
          saveState();
          appendDeployLog(dep, `$ docker build -t ${tag} .`, 'BUILD', 'INFO');
          await spawnDeployScript(dep, `docker build -t ${tag} .`, repoDir, env, 'BUILD');
          appProc = spawn(dockerBin, ['run', '--rm', '-p', `${port}:${port}`, '-e', `PORT=${port}`, tag], { cwd: repoDir, env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
        }
      } else {
        throw new Error(`Unsupported deploy type: ${finalType}`);
      }

      appProc.stdout?.on('data', (d) => appendDeployLog(dep, redact(d), 'RUNTIME', 'INFO'));
      appProc.stderr?.on('data', (d) => appendDeployLog(dep, redact(d), 'RUNTIME', 'WARN'));
      appProc.unref();
      dep.pid = appProc.pid;
      dep.status = 'RUNNING';
      dep.error = null;
      dep.startedAt = nowIso();
      const procEntry = { app: appProc, tunnel: null };
      runningDeploys.set(dep.id, procEntry);
      appendDeployLog(dep, `[OK] Running on ${dep.localUrl} (LAN: ${dep.lanUrl}) [${dep.effectiveRuntime}]`, 'RUNTIME', 'INFO');

      let resolvedCf = cfBin;
      if (dep.tunnelMode === 'TRY_CLOUDFLARE' && !resolvedCf) {
        resolvedCf = await ensureTermuxCloudflared(dep);
      }
      launchExposure(dep, procEntry, port, cfToken, dockerBin, resolvedCf);
      saveState();
      broadcast({ type: 'deploy', deploy: dep });
    }

    if (req.method === 'GET' && p === '/api/deploys') {
      syncDeployStates();
      const isRoot = typeof process.getuid === 'function' ? process.getuid() === 0 : false;
      return sendJson(res, 200, {
        deploys: state.deploys || [],
        env: {
          lanIp: getLanIp(),
          isRoot,
          hasSudo: Boolean(whichBinary('sudo')),
          hasGit: Boolean(whichBinary('git')),
          hasNode: Boolean(whichBinary('node')),
          hasNpm: Boolean(whichBinary('npm')),
          hasPython: Boolean(whichBinary('python3') || whichBinary('python')),
          hasDocker: Boolean(whichBinary('docker')),
          hasCloudflared: Boolean(whichBinary('cloudflared')),
          hasProotDistro: Boolean(whichBinary('proot-distro')),
          hasDebianRootfs: detectDebianRootfsInstalled(),
          hasQemu: Boolean(whichBinary('qemu-system-aarch64') || whichBinary('qemu-system-x86_64')),
          hasQemuImg: Boolean(whichBinary('qemu-img')),
        },
      });
    }

    if (req.method === 'POST' && p === '/api/deploys/start') {
      const body = await readJsonBody(req);
      const repoUrl = String(body.repoUrl || '').trim();
      const ghMatch = repoUrl.match(/^https:\/\/github\.com\/([a-zA-Z0-9._-]+)\/([a-zA-Z0-9._-]+?)(\.git)?\/?$/);
      if (!ghMatch) {
        return sendJson(res, 400, { error: 'Enter a valid GitHub HTTPS URL (https://github.com/owner/repo).' });
      }
      const branch = String(body.branch || '').trim();
      if (branch && !/^[a-zA-Z0-9._/\-]{1,80}$/.test(branch)) {
        return sendJson(res, 400, { error: 'Invalid branch name.' });
      }
      const port = Math.max(1024, Math.min(65535, Number(body.port) || 8080));
      const requestedType = String(body.type || 'AUTO').toUpperCase();
      const runtimeMode = String(body.runtimeMode || 'AUTO_DETECT').toUpperCase(); // AUTO_DETECT | PROOT_DEBIAN_ROOT | QEMU_DEBIAN_ROOT
      const tunnelMode = String(body.tunnelMode || 'LOCAL').toUpperCase(); // LOCAL | TRY_CLOUDFLARE | CLOUDFLARE_TOKEN | CUSTOM_UP
      const cfToken = String(body.cloudflareToken || '').trim();
      const customUpScript = String(body.customUpScript || '').replace(/\r\n/g, '\n').trim().slice(0, 4000);
      const runAsRoot = body.runAsRoot !== false;
      const commandBlocks = parseCommandBlocksInput(body);

      const gitBin = whichBinary('git');
      if (!gitBin) return sendJson(res, 400, { error: 'git is not installed on this host (Termux: pkg install git).' });
      if (tunnelMode === 'CLOUDFLARE_TOKEN' && !cfToken) {
        return sendJson(res, 400, { error: 'Enter your Cloudflare Tunnel token or choose TryCloudflare / Local / Custom Up.' });
      }

      const id = 'dep_' + crypto.randomUUID().slice(0, 8);
      const repoName = safeId(ghMatch[2], 'site');
      const repoDir = path.join(DIRS.deploys, `${repoName}_${id}`);
      const lanIp = getLanIp();
      const targetVmId = String(body.targetVmId || 'host').trim().slice(0, 64) || 'host';
      const targetVmName = String(body.targetVmName || 'Host').trim().slice(0, 64) || 'Host';
      const initialRuntime = runtimeMode === 'PROOT_DEBIAN_ROOT'
        ? (detectDebianRootfsInstalled() ? 'PROOT_DEBIAN_ROOT' : 'HOST')
        : runtimeMode === 'QEMU_DEBIAN_ROOT'
          ? 'QEMU_DEBIAN_ROOT'
          : (detectDebianRootfsInstalled() ? 'PROOT_DEBIAN_ROOT' : 'HOST');

      const dep = {
        id,
        name: String(body.name || repoName).trim().slice(0, 60) || repoName,
        repoUrl,
        branch: branch || 'default',
        dir: repoDir,
        type: requestedType,
        runtimeMode,
        effectiveRuntime: initialRuntime,
        port,
        runAsRoot,
        targetVmId,
        targetVmName,
        commandBlocks,
        customSteps: commandBlocks.map((b) => b.script),
        customUpScript,
        tunnelMode,
        localUrl: `http://127.0.0.1:${port}`,
        lanUrl: `http://${lanIp}:${port}`,
        publicUrl: null,
        status: 'CLONING',
        tunnelStatus: tunnelMode === 'LOCAL' ? 'OFF' : 'STARTING',
        pid: null,
        tunnelPid: null,
        logs: [`${nowIso().slice(11, 19)} [SYSTEM] Target: ${targetVmName} | Runtime: ${initialRuntime} | Root: ${runAsRoot ? 'ON' : 'OFF'}`],
        logEntries: [{ ts: nowIso().slice(11, 19), source: 'SYSTEM', level: 'INFO', message: `Target: ${targetVmName} | Runtime: ${initialRuntime} | Root: ${runAsRoot ? 'ON' : 'OFF'}` }],
        createdAt: nowIso(),
        startedAt: null,
        error: null,
      };
      state.deploys = [dep, ...(state.deploys || [])].slice(0, 30);
      saveState();
      broadcast({ type: 'deploy', deploy: dep });
      sendJson(res, 202, { deploy: dep });

      (async () => {
        try {
          fs.mkdirSync(DIRS.deploys, { recursive: true });
          const cloneArgs = ['clone', '--depth', '1'];
          if (branch) cloneArgs.push('-b', branch);
          cloneArgs.push(repoUrl, repoDir);
          appendDeployLog(dep, `$ git ${cloneArgs.join(' ')}`, 'BUILD', 'INFO');
          await new Promise((resolve, reject) => {
            const c = spawn(gitBin, cloneArgs, { stdio: ['ignore', 'pipe', 'pipe'] });
            c.stdout.on('data', (d) => appendDeployLog(dep, d.toString(), 'BUILD', 'INFO'));
            c.stderr.on('data', (d) => appendDeployLog(dep, d.toString(), 'BUILD', 'INFO'));
            c.on('error', reject);
            c.on('close', (code) => (code === 0 ? resolve() : reject(new Error(`git clone exited with code ${code}`))));
          });

          const finalType = requestedType === 'AUTO' ? detectDeployType(repoDir) : requestedType;
          dep.type = finalType;
          if ((finalType === 'DOCKER' || finalType === 'DOCKER_COMPOSE') && dep.port === 8080) {
            const detectedPort = detectComposePublishedPort(repoDir);
            if (detectedPort && detectedPort !== dep.port) {
              dep.port = detectedPort;
              dep.localUrl = `http://127.0.0.1:${detectedPort}`;
              dep.lanUrl = `http://${getLanIp()}:${detectedPort}`;
              appendDeployLog(dep, `Auto-detected project port :${detectedPort} from compose/Dockerfile.`, 'SYSTEM', 'INFO');
            }
          }
          if (runtimeMode === 'AUTO_DETECT') {
            if ((finalType === 'DOCKER' || finalType === 'DOCKER_COMPOSE') && !whichBinary('docker')) {
              dep.effectiveRuntime = 'QEMU_DEBIAN_ROOT';
            } else if (detectDebianRootfsInstalled()) {
              dep.effectiveRuntime = 'PROOT_DEBIAN_ROOT';
            } else {
              dep.effectiveRuntime = 'HOST';
            }
          }
          appendDeployLog(dep, `Detected stack: ${finalType} → runtime: ${dep.effectiveRuntime}`, 'SYSTEM', 'INFO');
          saveState();

          await launchDeployRuntime(dep, cfToken, true);
        } catch (err) {
          dep.status = 'ERROR';
          dep.error = err.message || 'Deploy failed';
          if (dep.tunnelStatus === 'STARTING') dep.tunnelStatus = 'OFF';
          appendDeployLog(dep, dep.error, 'SYSTEM', 'ERROR');
          saveState();
          broadcast({ type: 'deploy', deploy: dep });
        }
      })();
      return;
    }

    if (req.method === 'POST' && p === '/api/deploys/restart') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      if (!dep.dir || !fs.existsSync(dep.dir)) return sendJson(res, 409, { error: 'Project directory missing.' });
      stopDeployProcesses(dep.id);
      dep.status = 'DEPLOYING';
      dep.publicUrl = null;
      appendDeployLog(dep, 'Restarting deployment...', 'SYSTEM', 'INFO');
      saveState();
      sendJson(res, 202, { deploy: dep });
      (async () => {
        try {
          await launchDeployRuntime(dep, String(body.cloudflareToken || '').trim(), false);
        } catch (err) {
          dep.status = 'ERROR';
          dep.error = err.message || 'Restart failed';
          appendDeployLog(dep, dep.error, 'SYSTEM', 'ERROR');
          saveState();
          broadcast({ type: 'deploy', deploy: dep });
        }
      })();
      return;
    }

    if (req.method === 'POST' && p === '/api/deploys/rebuild') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      if (!dep.dir || !fs.existsSync(dep.dir)) return sendJson(res, 409, { error: 'Project directory missing.' });
      stopDeployProcesses(dep.id);
      dep.status = 'BUILDING';
      dep.publicUrl = null;
      appendDeployLog(dep, 'Pulling latest changes & rebuilding...', 'BUILD', 'INFO');
      saveState();
      sendJson(res, 202, { deploy: dep });
      (async () => {
        try {
          const gitBin = whichBinary('git');
          if (gitBin && fs.existsSync(path.join(dep.dir, '.git'))) {
            await spawnDeployScript(dep, 'git pull --ff-only || true', dep.dir, process.env, 'BUILD');
          }
          await launchDeployRuntime(dep, String(body.cloudflareToken || '').trim(), true);
        } catch (err) {
          dep.status = 'ERROR';
          dep.error = err.message || 'Rebuild failed';
          appendDeployLog(dep, dep.error, 'SYSTEM', 'ERROR');
          saveState();
          broadcast({ type: 'deploy', deploy: dep });
        }
      })();
      return;
    }

    if (req.method === 'POST' && p === '/api/deploys/blocks') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      dep.commandBlocks = parseCommandBlocksInput(body);
      dep.customSteps = dep.commandBlocks.map((b) => b.script);
      if (typeof body.customUpScript === 'string') {
        dep.customUpScript = body.customUpScript.replace(/\r\n/g, '\n').trim().slice(0, 4000);
      }
      appendDeployLog(dep, `Updated ${dep.commandBlocks.length} command block(s).`, 'SYSTEM', 'INFO');
      saveState();
      return sendJson(res, 200, { deploy: dep });
    }

    if (req.method === 'GET' && p === '/api/deploys/files') {
      const dep = (state.deploys || []).find((d) => d.id === urlObj.searchParams.get('id'));
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      if (!dep.dir || !fs.existsSync(dep.dir)) return sendJson(res, 409, { error: 'Project directory not created yet.' });
      const { target, relative } = resolveDeploySubPath(dep, urlObj.searchParams.get('sub') || '');
      if (!fs.existsSync(target) || !fs.statSync(target).isDirectory()) {
        return sendJson(res, 404, { error: 'Directory not found.' });
      }
      const files = fs.readdirSync(target).map((name) => {
        const full = path.join(target, name);
        let st;
        try { st = fs.statSync(full); } catch { return null; }
        return {
          name,
          relativePath: relative ? `${relative}/${name}` : name,
          isDirectory: st.isDirectory(),
          sizeBytes: st.size,
          modifiedMs: Math.round(st.mtimeMs),
        };
      }).filter(Boolean).sort((a, b) => Number(b.isDirectory) - Number(a.isDirectory) || a.name.localeCompare(b.name));
      return sendJson(res, 200, { subPath: relative, files });
    }

    if (req.method === 'GET' && p === '/api/deploys/files/read') {
      const dep = (state.deploys || []).find((d) => d.id === urlObj.searchParams.get('id'));
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const { target, relative } = resolveDeploySubPath(dep, urlObj.searchParams.get('path') || '');
      if (!fs.existsSync(target) || fs.statSync(target).isDirectory()) {
        return sendJson(res, 404, { error: 'File not found.' });
      }
      const stat = fs.statSync(target);
      if (stat.size > 512 * 1024) {
        return sendJson(res, 413, { error: 'File exceeds 512 KB editor limit.' });
      }
      const content = fs.readFileSync(target, 'utf8');
      return sendJson(res, 200, { relativePath: relative, content, sizeBytes: stat.size });
    }

    if (req.method === 'POST' && p === '/api/deploys/files/write') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const { target, relative } = resolveDeploySubPath(dep, body.path || '');
      if (!relative) return sendJson(res, 400, { error: 'File path required.' });
      fs.mkdirSync(path.dirname(target), { recursive: true });
      const content = String(body.content ?? '');
      fs.writeFileSync(target, content, 'utf8');
      appendDeployLog(dep, `Saved file ${relative} (${Buffer.byteLength(content, 'utf8')} bytes)`, 'SYSTEM', 'INFO');
      return sendJson(res, 200, { ok: true, relativePath: relative, sizeBytes: Buffer.byteLength(content, 'utf8') });
    }

    if (req.method === 'POST' && p === '/api/deploys/files/mkdir') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const { target, relative } = resolveDeploySubPath(dep, body.path || '');
      if (!relative) return sendJson(res, 400, { error: 'Folder name required.' });
      fs.mkdirSync(target, { recursive: true });
      return sendJson(res, 200, { ok: true, relativePath: relative });
    }

    if (req.method === 'POST' && p === '/api/deploys/files/delete') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const { target, relative } = resolveDeploySubPath(dep, body.path || '');
      if (!relative) return sendJson(res, 400, { error: 'Cannot delete workspace root.' });
      if (fs.existsSync(target)) {
        fs.rmSync(target, { recursive: true, force: true });
        appendDeployLog(dep, `Deleted ${relative}`, 'SYSTEM', 'WARN');
      }
      return sendJson(res, 200, { ok: true, deleted: relative });
    }

    if (req.method === 'GET' && p === '/api/deploys/env') {
      const dep = (state.deploys || []).find((d) => d.id === urlObj.searchParams.get('id'));
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const envFile = path.join(dep.dir, '.env');
      const entries = [];
      if (fs.existsSync(envFile)) {
        const raw = fs.readFileSync(envFile, 'utf8');
        for (const line of raw.split(/\r?\n/)) {
          const trimmed = line.trim();
          if (!trimmed || trimmed.startsWith('#')) continue;
          const idx = trimmed.indexOf('=');
          if (idx > 0) {
            entries.push({ key: trimmed.slice(0, idx).trim(), value: trimmed.slice(idx + 1) });
          }
        }
      }
      return sendJson(res, 200, { entries });
    }

    if (req.method === 'POST' && p === '/api/deploys/env') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      if (!dep.dir || !fs.existsSync(dep.dir)) return sendJson(res, 409, { error: 'Project directory missing.' });
      const entries = Array.isArray(body.entries) ? body.entries : [];
      const lines = entries
        .map((e) => ({ key: String(e.key || '').trim(), value: String(e.value ?? '').replace(/[\r\n]/g, '') }))
        .filter((e) => /^[A-Za-z_][A-Za-z0-9_]*$/.test(e.key))
        .map((e) => `${e.key}=${e.value}`);
      fs.writeFileSync(path.join(dep.dir, '.env'), lines.join('\n') + (lines.length ? '\n' : ''), 'utf8');
      appendDeployLog(dep, `Updated .env (${lines.length} variable(s))`, 'SYSTEM', 'INFO');
      return sendJson(res, 200, { ok: true, count: lines.length });
    }

    if (req.method === 'GET' && p === '/api/deploys/git') {
      const dep = (state.deploys || []).find((d) => d.id === urlObj.searchParams.get('id'));
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const gitBin = whichBinary('git');
      if (!gitBin || !fs.existsSync(path.join(dep.dir, '.git'))) {
        return sendJson(res, 200, { branch: dep.branch || 'unknown', branches: [], status: 'Not a git repository', commits: [] });
      }
      const runGit = (args) => {
        try { return execFileSync(gitBin, args, { cwd: dep.dir, encoding: 'utf8', timeout: 8000 }).trim(); } catch { return ''; }
      };
      const curBranch = runGit(['rev-parse', '--abbrev-ref', 'HEAD']) || dep.branch;
      const branches = runGit(['branch', '-a']).split('\n').map((s) => s.replace(/^\*?\s*/, '').trim()).filter(Boolean).slice(0, 20);
      const status = runGit(['status', '--short']) || 'Clean working tree';
      const commits = runGit(['log', '-n', '10', '--oneline']).split('\n').filter(Boolean);
      return sendJson(res, 200, { branch: curBranch, branches, status, commits });
    }

    if (req.method === 'POST' && p === '/api/deploys/git') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const gitBin = whichBinary('git');
      if (!gitBin) return sendJson(res, 400, { error: 'git binary not installed.' });
      const action = String(body.action || 'pull').toLowerCase();
      if (action === 'pull') {
        const out = runCommandQuick(gitBin, ['-C', dep.dir, 'pull', '--ff-only']) || 'Already up to date.';
        appendDeployLog(dep, `[git pull] ${out}`, 'BUILD', 'INFO');
        return sendJson(res, 200, { ok: true, output: out });
      }
      if (action === 'checkout') {
        const targetBranch = String(body.branch || '').trim();
        if (!/^[a-zA-Z0-9._/\-]{1,80}$/.test(targetBranch)) {
          return sendJson(res, 400, { error: 'Invalid branch name.' });
        }
        const out = runCommandQuick(gitBin, ['-C', dep.dir, 'checkout', targetBranch]) || `Switched to ${targetBranch}`;
        dep.branch = targetBranch;
        saveState();
        appendDeployLog(dep, `[git checkout] ${out}`, 'BUILD', 'INFO');
        return sendJson(res, 200, { ok: true, output: out });
      }
      return sendJson(res, 400, { error: `Unsupported git action: ${action}` });
    }

    if (req.method === 'GET' && p === '/api/deploys/ports') {
      const dep = (state.deploys || []).find((d) => d.id === urlObj.searchParams.get('id'));
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      const ss = whichBinary('ss');
      const netstat = whichBinary('netstat');
      const rawSockets = ss
        ? runCommandQuick(ss, ['-tln'])
        : netstat
          ? runCommandQuick(netstat, ['-tln'])
          : '';
      const rawPs = runCommandQuick('/bin/sh', ['-c', 'ps -ef 2>/dev/null | head -n 40 || ps aux 2>/dev/null | head -n 40 || true']);
      return sendJson(res, 200, {
        port: dep.port,
        appPid: dep.pid,
        tunnelPid: dep.tunnelPid,
        sockets: rawSockets.slice(0, 4000),
        processes: rawPs.slice(0, 4000),
      });
    }

    if (req.method === 'POST' && p === '/api/deploys/exec') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      if (!dep.dir || !fs.existsSync(dep.dir)) {
        return sendJson(res, 409, { error: 'Deployment directory does not exist yet.' });
      }
      const rawCmd = String(body.command || '').replace(/\r\n/g, '\n').trim();
      if (!rawCmd || rawCmd.length > 4000) {
        return sendJson(res, 400, { error: 'Enter a valid command (1-4000 chars).' });
      }
      const requestedCwd = body.cwd ? resolveDeploySubPath(dep, body.cwd).target : dep.dir;
      const runAsRoot = body.runAsRoot !== undefined ? Boolean(body.runAsRoot) : dep.runAsRoot;
      const execDep = { ...dep, runAsRoot };
      const tabLabel = String(body.terminalName || 'Terminal 1').slice(0, 24);
      // Route commands into the real Debian 12 QEMU root VM when active
      if (dep.effectiveRuntime === 'QEMU_DEBIAN_ROOT' && dep.vmId) {
        syncVmLiveStates();
        const vm = state.vms.find((v) => v.id === dep.vmId);
        if (vm && vm.pid && isPidAlive(vm.pid)) {
          const vmDir = dep.vmProjectDir || `/root/deploys/${safeId(dep.id)}`;
          const safeSub = body.cwd ? String(body.cwd).replace(/\.\./g, '').replace(/^\/+/, '').replace(/'/g, "'\\''") : '';
          const targetDir = safeSub ? `${vmDir}/${safeSub}` : vmDir;
          appendDeployLog(dep, `[${tabLabel} • VM root] # ${rawCmd}`, 'RUNTIME', 'INFO');
          let exitCode = 0;
          let output = '';
          try {
            output = (await runVmSshScript(vm, `cd '${targetDir}' 2>/dev/null || cd '${vmDir}'; ${rawCmd}`, dep, 'RUNTIME')).trimEnd();
          } catch (err) {
            exitCode = 1;
            output = err.message || 'VM command failed';
          }
          appendDeployLog(dep, `[${tabLabel} • VM root] exit=${exitCode}`, 'RUNTIME', exitCode === 0 ? 'INFO' : 'WARN');
          saveState();
          return sendJson(res, 200, {
            ok: exitCode === 0,
            exitCode,
            output,
            command: rawCmd,
            terminalName: tabLabel,
            cwd: safeSub || '',
          });
        }
      }
      const inv = buildShellInvocation(execDep, rawCmd, requestedCwd);
      appendDeployLog(dep, `[${tabLabel}] ${runAsRoot ? '#' : '$'} ${rawCmd}`, 'RUNTIME', 'INFO');
      const out = await new Promise((resolve) => {
        let buf = '';
        const child = spawn(inv.cmd, inv.args, { cwd: inv.proot ? undefined : requestedCwd, env: inv.env, stdio: ['ignore', 'pipe', 'pipe'] });
        const timer = setTimeout(() => { try { child.kill('SIGTERM'); } catch { /* ignore */ } buf += '\n[Timed out after 30s]'; }, 30000);
        child.stdout.on('data', (d) => { if (buf.length < 48000) buf += d.toString(); });
        child.stderr.on('data', (d) => { if (buf.length < 48000) buf += d.toString(); });
        child.on('error', (err) => { clearTimeout(timer); resolve({ exitCode: -1, output: err.message }); });
        child.on('close', (code) => { clearTimeout(timer); resolve({ exitCode: code ?? 0, output: buf.trimEnd() }); });
      });
      appendDeployLog(dep, `[${tabLabel}] exit=${out.exitCode}`, 'RUNTIME', out.exitCode === 0 ? 'INFO' : 'WARN');
      saveState();
      return sendJson(res, 200, {
        ok: out.exitCode === 0,
        exitCode: out.exitCode,
        output: out.output,
        command: rawCmd,
        terminalName: tabLabel,
        cwd: path.relative(dep.dir, requestedCwd).replace(/\\/g, '/'),
      });
    }

    if (req.method === 'POST' && p === '/api/deploys/stop') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      stopDeployProcesses(dep.id);
      if (dep.effectiveRuntime === 'QEMU_DEBIAN_ROOT' && dep.vmId) {
        syncVmLiveStates();
        const vm = state.vms.find((v) => v.id === dep.vmId);
        if (vm && vm.pid && isPidAlive(vm.pid)) {
          const tag = `moonvm-${safeId(dep.name, 'site').toLowerCase()}`;
          const vmDir = dep.vmProjectDir || `/root/deploys/${safeId(dep.id)}`;
          try {
            const stopCmd = dep.type === 'DOCKER_COMPOSE'
              ? `cd '${vmDir}' 2>/dev/null && (docker compose down || docker-compose down) || true`
              : `docker rm -f '${tag}' 2>/dev/null || true`;
            await runVmSshScript(vm, stopCmd, dep, 'SYSTEM');
          } catch { /* best-effort container cleanup */ }
        }
      }
      dep.status = 'STOPPED';
      dep.tunnelStatus = dep.tunnelMode === 'LOCAL' ? 'OFF' : 'STOPPED';
      dep.pid = null;
      dep.tunnelPid = null;
      dep.publicUrl = null;
      appendDeployLog(dep, 'Deployment stopped.', 'SYSTEM', 'INFO');
      saveState();
      return sendJson(res, 200, { deploy: dep });
    }

    if (req.method === 'POST' && p === '/api/deploys/root') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      dep.runAsRoot = Boolean(body.runAsRoot);
      appendDeployLog(dep, `Root permission on ${dep.targetVmName || 'Host'} set to ${dep.runAsRoot ? 'ON' : 'OFF'}`, 'SYSTEM', 'INFO');
      saveState();
      return sendJson(res, 200, { deploy: dep });
    }

    if (req.method === 'POST' && p === '/api/deploys/delete') {
      const body = await readJsonBody(req);
      const dep = (state.deploys || []).find((d) => d.id === body.id);
      if (!dep) return sendJson(res, 404, { error: 'Deployment not found' });
      stopDeployProcesses(dep.id);
      if (dep.dir && path.resolve(dep.dir).startsWith(path.resolve(DIRS.deploys) + path.sep)) {
        try { fs.rmSync(dep.dir, { recursive: true, force: true }); } catch { /* ignore */ }
      }
      state.deploys = (state.deploys || []).filter((d) => d.id !== dep.id);
      saveState();
      return sendJson(res, 200, { ok: true });
    }

    if (req.method === 'POST' && p === '/api/system/kill-all') {
      appendLog('WARN', 'Kill All requested — stopping all VMs, deploys, audio, and server.');
      for (const dep of (state.deploys || [])) {
        stopDeployProcesses(dep.id);
        dep.status = 'STOPPED';
        dep.pid = null;
        dep.tunnelPid = null;
      }
      for (const vm of state.vms) {
        if (vm.pid && isPidAlive(vm.pid)) {
          try { process.kill(vm.pid, 'SIGTERM'); } catch { /* ignore */ }
        }
        vm.status = 'STOPPED';
        vm.pid = null;
        vm.startedAt = null;
      }
      saveState();
      const pa = whichBinary('pulseaudio');
      if (pa) runCommandQuick(pa, ['--kill']);
      sendJson(res, 200, { ok: true, message: 'Stopping all MoonVM processes & server.' });
      setTimeout(() => process.exit(0), 250);
      return;
    }

    return sendJson(res, 404, { error: `Unknown endpoint: ${req.method} ${p}` });
  } catch (err) {
    appendLog('ERROR', `${req.method} ${p}: ${err.message}`);
    return sendJson(res, 500, { error: err.message || 'Internal server error' });
  }
});

// Minimal RFC 6455 WebSocket upgrade handler (zero external deps)
server.on('upgrade', (req, socket) => {
  const urlObj = new URL(req.url || '/', `http://${BIND_HOST}:${BIND_PORT}`);
  if (urlObj.pathname !== '/ws' || !isAuthorized(req, urlObj)) {
    socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
    socket.destroy();
    return;
  }
  const key = req.headers['sec-websocket-key'];
  if (!key) { socket.destroy(); return; }
  const accept = crypto.createHash('sha1').update(key + '258EAFA5-E914-47DA-95C5-C5AB0DC85B11').digest('base64');
  socket.write(
    'HTTP/1.1 101 Switching Protocols\r\n' +
    'Upgrade: websocket\r\n' +
    'Connection: Upgrade\r\n' +
    `Sec-WebSocket-Accept: ${accept}\r\n\r\n`
  );
  wsClients.add(socket);
  socket.write(encodeWsText(JSON.stringify({ type: 'welcome', system: collectSystemInfo() })));
  socket.on('close', () => wsClients.delete(socket));
  socket.on('error', () => wsClients.delete(socket));
});

server.listen(BIND_PORT, BIND_HOST, () => {
  appendLog('INFO', `MoonVM Automation Server listening on http://${BIND_HOST}:${BIND_PORT}`);
  appendLog('INFO', `Token file: ${TOKEN_FILE}`);
});
