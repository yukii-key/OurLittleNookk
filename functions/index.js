const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
initializeApp();

exports.notifyMessage = onDocumentCreated("rooms/{room}/messages/{id}", async (event) => {
  const m = event.data.data();
  const people = await getFirestore().collection(`rooms/${event.params.room}/people`).get();
  const sender = people.docs.find((d) => d.id === m.by)?.get("name") || "Your person";
  const tokens = people.docs.filter((d) => d.id !== m.by).map((d) => d.get("token")).filter(Boolean);
  if (!tokens.length) return;
  const body = { msg: m.text, voice: "🎙 Sent a voice note", song: "💝 Dedicated a song" }[m.type] || "💗 Sent you a sticker";
  await getMessaging().sendEachForMulticast({
    tokens,
    notification: { title: sender, body: String(body).slice(0, 120) },
    android: { priority: "high", notification: { channelId: "nook_messages", sound: "default" } },
  });
});
