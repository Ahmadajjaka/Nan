const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_ahmad_uid";
const ADMIN_EMAIL = "ahmadmamo88810@gmail.com";
const WORKER_UID = "worker_ali_uid";
const OUTSIDER_UID = "outsider_eve_uid";
const STORE_ID = "almamo_main";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msOffset = 2000) {
  return new Date(Date.now() - msOffset);
}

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

async function seedStoreAndWorker({ workerCanViewProfit = false, workerActive = true } = {}) {
  const ts = pastDate(5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("stores").doc(STORE_ID).set({
      ownerUid: ADMIN_UID,
      storeName: "متجر خردوات المامو",
      ownerName: "أحمد نوار المامو",
      primaryCurrency: "USD",
      numeralStyle: "LATIN",
      profitPercentMode: "MARKUP_ON_COST",
      archiveAfterDays: 180,
      memberUids: [ADMIN_UID, WORKER_UID],
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("stores").doc(STORE_ID).collection("members").doc(ADMIN_UID).set({
      uid: ADMIN_UID,
      storeOwnerUid: ADMIN_UID,
      email: ADMIN_EMAIL,
      displayName: "أحمد نوار المامو",
      role: "admin",
      active: true,
      devicePrefix: "A",
      canCreateSale: true,
      canViewCostPrice: true,
      canViewProfit: true,
      canEditPrices: true,
      canDeleteInvoice: true,
      canViewReports: true,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("stores").doc(STORE_ID).collection("members").doc(WORKER_UID).set({
      uid: WORKER_UID,
      storeOwnerUid: ADMIN_UID,
      email: "worker@example.com",
      displayName: "عامل المبيعات",
      role: "worker",
      active: workerActive,
      devicePrefix: "W1",
      canCreateSale: true,
      canViewCostPrice: false,
      canViewProfit: workerCanViewProfit,
      canEditPrices: false,
      canDeleteInvoice: false,
      canViewReports: false,
      createdAt: ts,
      updatedAt: ts,
    });
  });
}

test("Unauthenticated user cannot read or write store data", async () => {
  await seedStoreAndWorker();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("stores").doc(STORE_ID).get());
  await assertFails(unauthDb.collection("stores").doc(STORE_ID).collection("products").get());
});

test("Email spoofing attack: unverified email matching admin cannot create store", async () => {
  const spoofDb = testEnv.authenticatedContext(OUTSIDER_UID, {
    email: ADMIN_EMAIL,
    email_verified: false,
  }).firestore();
  const ts = pastDate();
  await assertFails(
    spoofDb.collection("stores").doc(STORE_ID).set({
      ownerUid: OUTSIDER_UID,
      storeName: "Spoofed",
      ownerName: "Attacker",
      primaryCurrency: "USD",
      numeralStyle: "LATIN",
      profitPercentMode: "MARKUP_ON_COST",
      archiveAfterDays: 180,
      memberUids: [OUTSIDER_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Bootstrap admin creates store, product, and invite; worker cannot escalate role to admin", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const ts = pastDate();

  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).set({
      ownerUid: ADMIN_UID,
      storeName: "متجر خردوات المامو",
      ownerName: "أحمد نوار المامو",
      primaryCurrency: "USD",
      numeralStyle: "LATIN",
      profitPercentMode: "MARKUP_ON_COST",
      archiveAfterDays: 180,
      memberUids: [ADMIN_UID],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("invites").doc("INV-1001").set({
      code: "INV-1001",
      storeOwnerUid: ADMIN_UID,
      createdBy: ADMIN_UID,
      devicePrefix: "W1",
      active: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  const workerDb = testEnv.authenticatedContext(WORKER_UID, {
    email: "worker@example.com",
    email_verified: true,
  }).firestore();

  // Worker CANNOT self-register as admin
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("members").doc(WORKER_UID).set({
      uid: WORKER_UID,
      storeOwnerUid: ADMIN_UID,
      email: "worker@example.com",
      displayName: "Rogue",
      role: "admin",
      active: true,
      devicePrefix: "W1",
      inviteCode: "INV-1001",
      canCreateSale: true,
      canViewCostPrice: true,
      canViewProfit: true,
      canEditPrices: true,
      canDeleteInvoice: true,
      canViewReports: true,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Worker CANNOT self-register with elevated permissions
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("members").doc(WORKER_UID).set({
      uid: WORKER_UID,
      storeOwnerUid: ADMIN_UID,
      email: "worker@example.com",
      displayName: "Worker",
      role: "worker",
      active: true,
      devicePrefix: "W1",
      inviteCode: "INV-1001",
      canCreateSale: true,
      canViewCostPrice: true,
      canViewProfit: false,
      canEditPrices: false,
      canDeleteInvoice: false,
      canViewReports: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Worker CAN join via active invite strictly as default sale-only worker
  await assertSucceeds(
    workerDb.collection("stores").doc(STORE_ID).collection("members").doc(WORKER_UID).set({
      uid: WORKER_UID,
      storeOwnerUid: ADMIN_UID,
      email: "worker@example.com",
      displayName: "Worker",
      role: "worker",
      active: true,
      devicePrefix: "W1",
      inviteCode: "INV-1001",
      canCreateSale: true,
      canViewCostPrice: false,
      canViewProfit: false,
      canEditPrices: false,
      canDeleteInvoice: false,
      canViewReports: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Worker CANNOT update own permissions later
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("members").doc(WORKER_UID).update({
      canViewProfit: true,
      updatedAt: pastDate(500),
    })
  );
});

test("Worker can create sale invoice and update product stock, but cannot read reports/expenses/audit_logs or delete invoices", async () => {
  await seedStoreAndWorker({ workerActive: true });
  const ts = pastDate();

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("stores").doc(STORE_ID).collection("products").doc("prod_1").set({
      storeOwnerUid: ADMIN_UID,
      memberUids: [ADMIN_UID, WORKER_UID],
      name: "مفك براغي صليبي",
      categoryId: "cat_tools",
      unit: "قطعة",
      purchasePrice: 2.0,
      purchaseCurrency: "USD",
      weightedAvgCostUsd: 2.0,
      retailPrice: 3.5,
      wholesalePrice: 3.0,
      saleCurrency: "USD",
      quantity: 20,
      minStockAlert: 5,
      createdBy: ADMIN_UID,
      deleted: false,
      createdAt: ts,
      updatedAt: ts,
    });
    await db.collection("stores").doc(STORE_ID).collection("expenses").doc("exp_1").set({
      storeOwnerUid: ADMIN_UID,
      reportViewerUids: [ADMIN_UID],
      category: "إيجار",
      title: "إيجار المحل",
      amount: 100,
      currency: "USD",
      exchangeRateSnapshot: 15000,
      amountUsd: 100,
      expenseDate: "2026-11-27",
      createdBy: ADMIN_UID,
      deleted: false,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const workerDb = testEnv.authenticatedContext(WORKER_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  // Active worker CAN list shared store products
  await assertSucceeds(
    workerDb.collection("stores").doc(STORE_ID).collection("products")
      .where("storeOwnerUid", "==", ADMIN_UID)
      .get()
  );

  // Worker creates SALE invoice
  await assertSucceeds(
    workerDb.collection("stores").doc(STORE_ID).collection("invoices").doc("inv_w1_1").set({
      storeOwnerUid: ADMIN_UID,
      memberUids: [ADMIN_UID, WORKER_UID],
      invoiceNumber: "W1-0001",
      invoiceType: "SALE",
      partyName: "زبون نقدي",
      paymentMethod: "CASH",
      currency: "USD",
      exchangeRateSnapshot: 15000,
      subtotalUsd: 7.0,
      discountUsd: 0.0,
      totalUsd: 7.0,
      paidUsd: 7.0,
      remainingUsd: 0.0,
      totalProfitUsd: 3.0,
      status: "ACTIVE",
      operationId: "op_1",
      createdBy: WORKER_UID,
      createdByName: "عامل المبيعات",
      deleted: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Second worker joins and creates a SALE invoice; Admin sees BOTH workers' invoices
  const WORKER2_UID = "worker_2_uid";
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("stores").doc(STORE_ID).collection("members").doc(WORKER2_UID).set({
      uid: WORKER2_UID,
      storeOwnerUid: ADMIN_UID,
      email: "worker2@example.com",
      displayName: "عامل ثاني",
      role: "worker",
      active: true,
      devicePrefix: "W2",
      canCreateSale: true,
      canViewCostPrice: false,
      canViewProfit: false,
      canEditPrices: false,
      canDeleteInvoice: false,
      canViewReports: false,
      createdAt: ts,
      updatedAt: ts,
    });
  });

  const worker2Db = testEnv.authenticatedContext(WORKER2_UID).firestore();
  await assertSucceeds(
    worker2Db.collection("stores").doc(STORE_ID).collection("products").get()
  );
  await assertSucceeds(
    worker2Db.collection("stores").doc(STORE_ID).collection("invoices").doc("inv_w2_1").set({
      storeOwnerUid: ADMIN_UID,
      memberUids: [ADMIN_UID, WORKER_UID, WORKER2_UID],
      invoiceNumber: "W2-0001",
      invoiceType: "SALE",
      partyName: "زبون ثاني",
      paymentMethod: "CASH",
      currency: "USD",
      exchangeRateSnapshot: 15000,
      subtotalUsd: 14.0,
      discountUsd: 0.0,
      totalUsd: 14.0,
      paidUsd: 14.0,
      remainingUsd: 0.0,
      totalProfitUsd: 6.0,
      status: "ACTIVE",
      operationId: "op_w2_1",
      createdBy: WORKER2_UID,
      createdByName: "عامل ثاني",
      deleted: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Admin can list all workers' invoices
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("invoices").get()
  );

  // Worker CANNOT create PURCHASE invoice
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("invoices").doc("inv_w1_2").set({
      storeOwnerUid: ADMIN_UID,
      memberUids: [ADMIN_UID, WORKER_UID],
      invoiceNumber: "W1-0002",
      invoiceType: "PURCHASE",
      partyName: "مورد",
      paymentMethod: "CASH",
      currency: "USD",
      exchangeRateSnapshot: 15000,
      subtotalUsd: 10.0,
      discountUsd: 0.0,
      totalUsd: 10.0,
      paidUsd: 10.0,
      remainingUsd: 0.0,
      totalProfitUsd: 0.0,
      status: "ACTIVE",
      operationId: "op_2",
      createdBy: WORKER_UID,
      createdByName: "عامل المبيعات",
      deleted: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Worker updates product quantity on sale, but cannot overwrite retailPrice
  await assertSucceeds(
    workerDb.collection("stores").doc(STORE_ID).collection("products").doc("prod_1").update({
      quantity: 18,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("products").doc("prod_1").update({
      retailPrice: 0.1,
      updatedAt: pastDate(500),
    })
  );

  // Worker CANNOT read expenses or list audit_logs
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("expenses").doc("exp_1").get()
  );
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("audit_logs").get()
  );

  // Admin CAN read expenses, cancel invoice, and suspend worker immediately
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("expenses").get()
  );
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("invoices").doc("inv_w1_1").update({
      status: "CANCELLED",
      deleted: true,
      updatedAt: pastDate(200),
    })
  );
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("members").doc(WORKER2_UID).update({
      active: false,
      updatedAt: pastDate(200),
    })
  );
  await assertFails(
    worker2Db.collection("stores").doc(STORE_ID).collection("products").get()
  );

  // Outsider has zero access
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();
  await assertFails(outsiderDb.collection("stores").doc(STORE_ID).collection("products").doc("prod_1").get());
  await assertFails(outsiderDb.collection("stores").doc(STORE_ID).collection("invoices").get());
});

test("Google Drive backup metadata, backup logs, and owner withdrawals are strictly enforced", async () => {
  await seedStoreAndWorker({ workerActive: true });
  const ts = pastDate();

  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const workerDb = testEnv.authenticatedContext(WORKER_UID, {
    email: "worker@example.com",
    email_verified: true,
  }).firestore();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();

  // Admin CAN write & read admin_config/backup
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("admin_config").doc("backup").set({
      storeOwnerUid: ADMIN_UID,
      updatedByUid: ADMIN_UID,
      backupAccountEmail: "mamo.backup@gmail.com",
      backupFolderId: "folder_123",
      autoBackupEnabled: true,
      scheduleHour: 2,
      wifiOnly: true,
      retentionCount: 30,
      lastBackupAt: 1732700000000,
      lastBackupSizeBytes: 8192,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("admin_config").doc("backup").get()
  );

  // Worker & Outsider CANNOT read or write admin_config/backup
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("admin_config").doc("backup").get()
  );
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("admin_config").doc("backup").set({
      storeOwnerUid: ADMIN_UID,
      updatedByUid: WORKER_UID,
      backupAccountEmail: "rogue@gmail.com",
      backupFolderId: "x",
      autoBackupEnabled: false,
      scheduleHour: 2,
      wifiOnly: true,
      retentionCount: 30,
      lastBackupAt: 0,
      lastBackupSizeBytes: 0,
      updatedAt: ts,
    })
  );
  await assertFails(
    outsiderDb.collection("stores").doc(STORE_ID).collection("admin_config").doc("backup").get()
  );

  // Admin CAN write & read backup_logs, Worker & Outsider DENIED
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("backup_logs").doc("blog_1").set({
      storeOwnerUid: ADMIN_UID,
      actorUid: ADMIN_UID,
      operationType: "BACKUP",
      triggerSource: "MANUAL",
      status: "SUCCESS",
      fileName: "almamo_backup_20261128_020000.almamo.enc",
      driveFileId: "drive_file_1",
      sizeBytes: 10240,
      checksumSha256: "abc123def456",
      backupAccountEmail: "mamo.backup@gmail.com",
      formatVersion: 2,
      summary: "نسخة مشفرة ناجحة",
      errorMessage: "",
      createdAt: ts,
    })
  );
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("backup_logs").get()
  );
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("backup_logs").doc("blog_2").set({
      storeOwnerUid: ADMIN_UID,
      actorUid: WORKER_UID,
      operationType: "BACKUP",
      triggerSource: "MANUAL",
      status: "SUCCESS",
      fileName: "x.almamo.enc",
      driveFileId: "d",
      sizeBytes: 100,
      checksumSha256: "abc",
      backupAccountEmail: "x@gmail.com",
      formatVersion: 2,
      summary: "x",
      errorMessage: "",
      createdAt: ts,
    })
  );

  // Admin CAN record OWNER_WITHDRAWAL expense
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("expenses").doc("exp_wd_1").set({
      storeOwnerUid: ADMIN_UID,
      reportViewerUids: [ADMIN_UID],
      category: "سحب شخصي للمالك",
      title: "سحب شخصي يومي",
      amount: 50,
      currency: "USD",
      exchangeRateSnapshot: 15000,
      amountUsd: 50,
      expenseDate: "2026-11-28",
      entryType: "OWNER_WITHDRAWAL",
      createdBy: ADMIN_UID,
      deleted: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );
});

test("Compressed text-only Firebase snapshots allow GZIP text/JSON and strictly reject PDF/images", async () => {
  await seedStoreAndWorker({ workerActive: true });
  const ts = pastDate();

  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();
  const workerDb = testEnv.authenticatedContext(WORKER_UID, {
    email: "worker@example.com",
    email_verified: true,
  }).firestore();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();

  const validSnapshot = {
    storeOwnerUid: ADMIN_UID,
    fileName: "almamo_compressed_20261128.json",
    fileExtension: "json",
    mimeType: "application/json",
    encoding: "gzip+base64",
    sourceType: "FIRESTORE_COMPRESSED_SYNC",
    rawBytes: 4096,
    compressedBytes: 720,
    compressionRatioPercent: 82,
    recordCount: 45,
    checksumSha256: "a".repeat(64),
    payloadText: "H4sIAAAAAAAA/6tWKkktLlGyUlAqS8wpTtVRKi1OLUpVslIyNDAw1AEA8H1b5w0AAAA=",
    createdBy: ADMIN_UID,
    createdByName: "أحمد نوار المامو",
    createdAt: ts,
  };

  // Admin CAN upload GZIP-compressed JSON/TXT snapshot
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").doc("snap_1").set(validSnapshot)
  );
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").get()
  );

  // Rules MUST REJECT PDF and image uploads even from Admin
  await assertFails(
    adminDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").doc("snap_pdf").set({
      ...validSnapshot,
      fileName: "invoice.pdf",
      fileExtension: "pdf",
      mimeType: "application/pdf",
      sourceType: "TEXT_FILE_UPLOAD",
    })
  );
  await assertFails(
    adminDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").doc("snap_img").set({
      ...validSnapshot,
      fileName: "photo.png",
      fileExtension: "png",
      mimeType: "image/png",
      sourceType: "TEXT_FILE_UPLOAD",
    })
  );

  // Worker & Outsider CANNOT read, create, or delete compressed_snapshots
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").get()
  );
  await assertFails(
    outsiderDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").doc("snap_1").get()
  );
  await assertFails(
    workerDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").doc("snap_1").delete()
  );

  // Admin CAN delete compressed_snapshots and operational collections during Store Data Reset
  await assertSucceeds(
    adminDb.collection("stores").doc(STORE_ID).collection("compressed_snapshots").doc("snap_1").delete()
  );
});


