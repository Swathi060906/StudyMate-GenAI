const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_studymate_123";
const BOB_UID = "bob_studymate_456";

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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write any StudyMate data", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("documents").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("notes").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      fullName: "Intruder",
      email: "intruder@example.com",
      onboardingComplete: false,
      streakDays: 0,
      totalStudyMinutes: 0,
      createdAt: past,
      updatedAt: past,
      lastLoginAt: past,
    })
  );
});

test("Owner can create, read, update UserProfile; cross-user and ghost fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const recent = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      fullName: "Swathi Nair",
      email: "swathi@example.com",
      photoUrl: "https://lh3.googleusercontent.com/avatar.png",
      onboardingComplete: true,
      streakDays: 1,
      totalStudyMinutes: 0,
      createdAt: past,
      updatedAt: past,
      lastLoginAt: past,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      studyGoal: "Master Organic Chemistry",
      totalStudyMinutes: 25,
      updatedAt: recent,
      lastLoginAt: recent,
    })
  );

  // Cross-user read & write denied (PII isolation)
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      fullName: "Hacked",
      updatedAt: recent,
    })
  );

  // Immutable createdAt mutation denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: recent,
      updatedAt: recent,
    })
  );

  // Shadow/ghost field denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: recent,
    })
  );

  // Future timestamp denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      updatedAt: new Date(Date.now() + 120000),
    })
  );
});

test("Owner manages StudyDocuments, rejects @DocumentId field and cross-user access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 4000);
  const recent = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("documents").doc("doc_1").set({
      userId: ALICE_UID,
      title: "Cell Biology Ch 1",
      fileName: "cell_biology.pdf",
      pageCount: 12,
      fileSizeBytes: 245760,
      extractedText: "Cells are the basic unit of life...",
      summary: "Overview of eukaryotic and prokaryotic cells.",
      keyConcepts: ["Mitochondria", "Nucleus", "Ribosomes"],
      status: "READY",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("documents").orderBy("createdAt", "desc").get()
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("documents").doc("doc_1").update({
      summary: "Updated concise summary.",
      updatedAt: recent,
    })
  );

  // Cross-user list & get denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("documents").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("documents").doc("doc_1").get());

  // Reject forbidden @DocumentId "id" field on create
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("documents").doc("doc_2").set({
      id: "doc_2",
      userId: ALICE_UID,
      title: "Bad Doc",
      fileName: "bad.pdf",
      pageCount: 1,
      fileSizeBytes: 100,
      keyConcepts: [],
      status: "READY",
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("ChatMessages, SavedNotes, QuizResults, Flashcards, and WeakTopics enforce strict ownership and bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 4000);
  const recent = new Date(Date.now() - 1000);

  // Chat message
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chatMessages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "user",
      content: "Explain ATP synthesis simply.",
      createdAt: past,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("chatMessages").get());

  // Saved note
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1").set({
      userId: ALICE_UID,
      title: "ATP Summary",
      content: "ATP is generated via oxidative phosphorylation.",
      category: "SUMMARY",
      sourceDocTitle: "Cell Biology Ch 1",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_bad").set({
      userId: ALICE_UID,
      title: "Invalid Category",
      content: "Bad",
      category: "UNKNOWN",
      createdAt: past,
      updatedAt: past,
    })
  );

  // Quiz result (immutable once written, score <= totalQuestions)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("quizzes").doc("quiz_1").set({
      userId: ALICE_UID,
      topic: "Cellular Respiration",
      score: 4,
      totalQuestions: 5,
      percentage: 80,
      weakSubtopics: ["Electron Transport Chain"],
      createdAt: past,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("quizzes").doc("quiz_1").update({
      score: 5,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("quizzes").doc("quiz_invalid").set({
      userId: ALICE_UID,
      topic: "Cheat Quiz",
      score: 10,
      totalQuestions: 5,
      percentage: 100,
      weakSubtopics: [],
      createdAt: past,
    })
  );

  // Flashcard
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("flashcards").doc("card_1").set({
      userId: ALICE_UID,
      deckTitle: "Cell Biology",
      front: "What is the powerhouse of the cell?",
      back: "Mitochondria",
      mastered: false,
      reviewCount: 1,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("flashcards").doc("card_1").update({
      mastered: true,
      reviewCount: 2,
      updatedAt: recent,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("flashcards").get());

  // Weak topic
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("weakTopics").doc("wt_1").set({
      userId: ALICE_UID,
      topic: "Electron Transport Chain",
      subject: "Biology",
      accuracyPercent: 45,
      missCount: 3,
      recommendation: "Review proton gradient steps and ATP synthase.",
      resolved: false,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("weakTopics").doc("wt_1").update({
      resolved: true,
      accuracyPercent: 85,
      updatedAt: recent,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("weakTopics").get());

  // Cross-user DELETE denial across EVERY collection
  await assertFails(bobDb.collection("users").doc(ALICE_UID).delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("chatMessages").doc("msg_1").delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("notes").doc("note_1").delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("quizzes").doc("quiz_1").delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("flashcards").doc("card_1").delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("weakTopics").doc("wt_1").delete());
});

test("Settings (darkMode) and all learning data persist across logout, account switch, and re-login", async () => {
  const past = new Date(Date.now() - 4000);
  const recent = new Date(Date.now() - 1000);

  // Session 1: Alice signs in, saves profile setting darkMode=true + all learning artifacts
  const aliceDb1 = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(
    aliceDb1.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      fullName: "Swathi Nair",
      email: "swathi@example.com",
      darkMode: false,
      onboardingComplete: true,
      streakDays: 1,
      totalStudyMinutes: 10,
      createdAt: past,
      updatedAt: past,
      lastLoginAt: past,
    })
  );
  await assertSucceeds(
    aliceDb1.collection("users").doc(ALICE_UID).update({
      darkMode: true,
      studyGoal: "Complete Biology Unit 2",
      updatedAt: recent,
    })
  );
  await assertSucceeds(
    aliceDb1.collection("users").doc(ALICE_UID).collection("documents").doc("doc_persist").set({
      userId: ALICE_UID,
      title: "Biology Unit 2",
      fileName: "unit2.pdf",
      pageCount: 8,
      fileSizeBytes: 120000,
      summary: "Cell division summary",
      keyConcepts: ["Mitosis", "Meiosis"],
      status: "READY",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(aliceDb1.collection("users").doc(ALICE_UID).update({ darkMode: "yes", updatedAt: recent }));

  // Session 2: Bob logs in on same device — cannot read or delete Alice's persisted document
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("documents").doc("doc_persist").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("documents").doc("doc_persist").delete());
  const bobDocs = await assertSucceeds(bobDb.collection("users").doc(BOB_UID).collection("documents").get());
  if (bobDocs.size !== 0) throw new Error("Expected Bob's document space to be empty");

  // Session 3: Alice logs back in — darkMode, goal, and document are still persisted
  const aliceDb2 = testEnv.authenticatedContext(ALICE_UID).firestore();
  const profileSnap = await assertSucceeds(aliceDb2.collection("users").doc(ALICE_UID).get());
  if (profileSnap.data().darkMode !== true) throw new Error("Expected darkMode=true to persist");
  if (profileSnap.data().studyGoal !== "Complete Biology Unit 2") throw new Error("Expected studyGoal to persist");
  const docSnap = await assertSucceeds(
    aliceDb2.collection("users").doc(ALICE_UID).collection("documents").doc("doc_persist").get()
  );
  if (!docSnap.exists) throw new Error("Expected uploaded document to persist after re-login");
});

