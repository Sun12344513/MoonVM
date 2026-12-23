const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_moonvm_1";
const BOB_UID = "bob_moonvm_2";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any MoonVM collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);
  await assertFails(unauth.collection(`users/${ALICE_UID}/vms`).get());
  await assertFails(unauth.collection(`users/${ALICE_UID}/hosts`).doc("host_1").set({
    name: "Local Termux",
    adapter: "TERMUX",
    address: "127.0.0.1",
    sshPort: 8022,
    username: "u0_a123",
    apiPort: 0,
    vncPortBase: 5900,
    architecture: "aarch64",
    authMethod: "PASSWORD",
    createdAt: ts,
    updatedAt: ts,
  }));
});

test("Cross-user isolation blocks Bob from accessing Alice's VMs, hosts, and SSH bookmarks", async () => {
  const ts = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${ALICE_UID}/hosts/host_1`).set({
      name: "Alice Termux",
      adapter: "TERMUX",
      address: "127.0.0.1",
      sshPort: 8022,
      username: "u0_a100",
      apiPort: 8080,
      vncPortBase: 5900,
      architecture: "aarch64",
      authMethod: "KEY",
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bob.doc(`users/${ALICE_UID}/hosts/host_1`).get());
  await assertFails(bob.collection(`users/${ALICE_UID}/hosts`).get());
  await assertFails(bob.doc(`users/${ALICE_UID}/hosts/host_1`).update({
    name: "Hijacked",
    updatedAt: new Date(Date.now() - 500),
  }));
});

test("Owner can create, list, update, and reject shadow fields/secrets across MoonVM collections", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  // Host create & update
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/hosts/host_1`).set({
    name: "Termux Phone",
    adapter: "TERMUX",
    address: "127.0.0.1",
    sshPort: 8022,
    username: "u0_a234",
    apiPort: 0,
    vncPortBase: 5900,
    architecture: "aarch64",
    authMethod: "PASSWORD",
    kvmAvailable: false,
    createdAt: created,
    updatedAt: created,
  }));
  await assertSucceeds(alice.collection(`users/${ALICE_UID}/hosts`).get());
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/hosts/host_1`).update({
    lastSeenSummary: "QEMU 9.x detected",
    updatedAt: updated,
  }));
  // Reject ghost password field
  await assertFails(alice.doc(`users/${ALICE_UID}/hosts/host_secret`).set({
    name: "Bad Host",
    adapter: "LINUX",
    address: "10.0.0.5",
    sshPort: 22,
    username: "root",
    apiPort: 0,
    vncPortBase: 5900,
    architecture: "x86_64",
    authMethod: "PASSWORD",
    password: "leaked_plaintext_password",
    createdAt: created,
    updatedAt: created,
  }));

  // VM create, partial update, reject future timestamp & immutable createdAt change
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/vms/vm_1`).set({
    hostId: "host_1",
    name: "Debian ARM64",
    osPreset: "Debian 12",
    architecture: "aarch64",
    cpuCores: 2,
    ramMb: 1024,
    diskPath: "~/MoonVM/VirtualDisks/debian.qcow2",
    diskFormat: "QCOW2",
    bootOrder: "dc",
    firmware: "UEFI",
    networkMode: "USER",
    portForwards: "2222:22",
    displayAdapter: "virtio-gpu-pci",
    vncPort: 5900,
    qmpPort: 4444,
    headless: false,
    lowMemoryMode: true,
    audioEnabled: false,
    usbTablet: true,
    status: "STOPPED",
    createdAt: created,
    updatedAt: created,
  }));
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/vms/vm_1`).update({
    status: "RUNNING",
    updatedAt: updated,
  }));
  await assertFails(alice.doc(`users/${ALICE_UID}/vms/vm_1`).update({
    createdAt: updated,
    updatedAt: updated,
  }));
  await assertFails(alice.doc(`users/${ALICE_UID}/vms/vm_future`).set({
    hostId: "host_1",
    name: "Future VM",
    osPreset: "Alpine",
    architecture: "x86_64",
    cpuCores: 1,
    ramMb: 512,
    diskPath: "~/vm.qcow2",
    diskFormat: "QCOW2",
    bootOrder: "c",
    firmware: "BIOS",
    networkMode: "USER",
    displayAdapter: "std",
    vncPort: 5901,
    qmpPort: 4445,
    headless: true,
    lowMemoryMode: true,
    audioEnabled: false,
    usbTablet: true,
    status: "STOPPED",
    createdAt: new Date(Date.now() + 60000),
    updatedAt: new Date(Date.now() + 60000),
  }));

  // Disk, ISO, Snapshot, SSH Bookmark, Workspace Prefs
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/disks/disk_1`).set({
    hostId: "host_1",
    name: "debian.qcow2",
    path: "~/MoonVM/VirtualDisks/debian.qcow2",
    format: "QCOW2",
    capacityGb: 16,
    actualBytes: 0,
    health: "Healthy",
    createdAt: created,
    updatedAt: created,
  }));
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/isos/iso_1`).set({
    hostId: "host_1",
    filename: "debian-12-arm64.iso",
    path: "~/MoonVM/ISO/debian-12-arm64.iso",
    sizeBytes: 620000000,
    architecture: "aarch64",
    createdAt: created,
    updatedAt: created,
  }));
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/snapshots/snap_1`).set({
    vmId: "vm_1",
    hostId: "host_1",
    name: "clean-boot",
    description: "Initial install snapshot",
    sizeNote: "0 MB delta",
    createdAt: created,
    updatedAt: created,
  }));
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/sshBookmarks/bm_1`).set({
    label: "Termux Local",
    host: "127.0.0.1",
    port: 8022,
    username: "u0_a234",
    authMethod: "PASSWORD",
    timeoutSec: 15,
    hostId: "host_1",
    secretRefId: "bm_1",
    createdAt: created,
    updatedAt: created,
  }));
  await assertFails(alice.doc(`users/${ALICE_UID}/sshBookmarks/bm_bad`).set({
    label: "Leak Test",
    host: "127.0.0.1",
    port: 8022,
    username: "root",
    authMethod: "KEY",
    timeoutSec: 15,
    privateKey: "-----BEGIN OPENSSH PRIVATE KEY-----",
    createdAt: created,
    updatedAt: created,
  }));
  await assertSucceeds(alice.doc(`users/${ALICE_UID}/preferences/settings`).set({
    setupCompleted: true,
    defaultScaling: "FIT",
    terminalFontSp: 12,
    lowMemoryWarnMb: 768,
    logRetentionLines: 2000,
    defaultAdapter: "TERMUX",
    createdAt: created,
    updatedAt: created,
  }));
  // Reject @DocumentId `id` inside payload
  await assertFails(alice.doc(`users/${ALICE_UID}/disks/disk_bad`).set({
    id: "disk_bad",
    hostId: "host_1",
    name: "bad.qcow2",
    path: "~/bad.qcow2",
    format: "QCOW2",
    capacityGb: 8,
    actualBytes: 0,
    health: "Healthy",
    createdAt: created,
    updatedAt: created,
  }));
});
