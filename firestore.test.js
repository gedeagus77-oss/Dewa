const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_admin_uid";
const BOB_UID = "bob_other_uid";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write residents, auditLogs, notifications, or settings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("residents").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("auditLogs").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("notifications").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").set({
      userId: ALICE_UID,
      code: "WRG-001",
      namaWarga: "I Made Rumana",
      alamat: "Dauh Uma",
      latitude: -8.528974,
      longitude: 115.316569,
      status: "Krama Banjar",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, update, list, and delete valid residents; rejects @DocumentId id field and invalid status", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);

  // Valid create matching Kotlin ResidentRepository payload (omits @DocumentId `id`)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").set({
      userId: ALICE_UID,
      code: "WRG-001",
      namaWarga: "I Made Rumana (Kelihan Banjar)",
      alamat: "Dauh Uma",
      latitude: -8.528974,
      longitude: 115.316569,
      status: "Krama Banjar",
      noHp: "0811-1842-428",
      fotoWarga: "https://drive.google.com/file/d/1o2CymZfEPU49fH8P7d76Cn0GrD1TRHsw/view?usp=drivesdk",
      driveFileId: "1o2CymZfEPU49fH8P7d76Cn0GrD1TRHsw",
      updatedByEmail: "gedeagus77@gmail.com",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid list on user-scoped subcollection (even before or after records exist)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").get()
  );

  // Valid partial update (preserves createdAt and userId)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").update({
      status: "Usaha",
      alamat: "Kaje Kauh",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject writing explicit `id` field when @DocumentId is used
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-002").set({
      id: "WRG-002",
      userId: ALICE_UID,
      code: "WRG-002",
      namaWarga: "Ghost Id Field",
      alamat: "Dauh Uma",
      latitude: -8.52,
      longitude: 115.31,
      status: "Warga Tetap",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid status enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-003").set({
      userId: ALICE_UID,
      code: "WRG-003",
      namaWarga: "Invalid Status",
      alamat: "Dauh Uma",
      latitude: -8.52,
      longitude: 115.31,
      status: "Tamu Gelap",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-004").set({
      userId: ALICE_UID,
      code: "WRG-004",
      namaWarga: "Future Timestamp",
      alamat: "Dauh Uma",
      latitude: -8.52,
      longitude: 115.31,
      status: "Warga Tetap",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").delete()
  );
});

test("Cross-user isolation: Bob cannot read or write Alice's residents, auditLogs, or notifications", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").set({
      userId: ALICE_UID,
      code: "WRG-001",
      namaWarga: "I Made Rumana",
      alamat: "Dauh Uma",
      latitude: -8.528974,
      longitude: 115.316569,
      status: "Krama Banjar",
      noHp: "0811-1842-428",
      createdAt: new Date(Date.now() - 5000),
      updatedAt: new Date(Date.now() - 5000),
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("residents").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("residents").doc("WRG-001").update({
      namaWarga: "Hijacked",
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("auditLogs").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("notifications").get()
  );
});

test("Audit logs are append-only (immutable) and notifications only allow marking seen", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 3000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_1").set({
      userId: ALICE_UID,
      action: "CREATE",
      residentCode: "WRG-001",
      residentName: "I Made Rumana",
      summary: "Menambahkan data warga WRG-001",
      actorEmail: "gedeagus77@gmail.com",
      actorUid: ALICE_UID,
      createdAt: created,
    })
  );

  // Audit logs cannot be updated or deleted
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_1").update({
      summary: "Tampered log",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("auditLogs").doc("log_1").delete()
  );

  // Notifications create & mark seen
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_1").set({
      userId: ALICE_UID,
      title: "Data Warga Ditambahkan",
      message: "Admin menambahkan WRG-001 (I Made Rumana)",
      actionType: "CREATE",
      residentCode: "WRG-001",
      actorEmail: "gedeagus77@gmail.com",
      seen: false,
      createdAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_1").update({
      seen: true,
    })
  );

  // Cannot alter notification message
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("notif_1").update({
      message: "Tampered message",
      seen: true,
    })
  );

  // Settings config create & update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("settings").doc("sheet_config").set({
      userId: ALICE_UID,
      spreadsheetId: "1abc",
      spreadsheetUrl: "https://docs.google.com/spreadsheets/d/1abc/edit",
      sheetTabName: "Data_Warga",
      driveFolderId: "folder_1",
      driveFolderName: "Foto_Peta_Warga",
      publicShareEnabled: true,
      updatedAt: created,
    })
  );
});
