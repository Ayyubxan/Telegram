// FORK MOD (gmail push): Gmail users.watch -> Pub/Sub "gmail-push" -> this function -> FCM topic -> the phone syncs.
// The FCM topic is derived from the mailbox address exactly like GmailPush.fcmTopic() in the app.
const functions = require('@google-cloud/functions-framework');
const crypto = require('crypto');
const { initializeApp } = require('firebase-admin/app');
const { getMessaging } = require('firebase-admin/messaging');

initializeApp();

function fcmTopic(email) {
  const h = crypto.createHash('sha256').update(email.trim().toLowerCase(), 'utf8').digest('hex');
  return 'gmail_' + h.slice(0, 32);
}

functions.cloudEvent('gmailPush', async (event) => {
  const raw = event.data && event.data.message && event.data.message.data;
  if (!raw) return;
  let note;
  try {
    note = JSON.parse(Buffer.from(raw, 'base64').toString('utf8')); // {emailAddress, historyId}
  } catch (e) {
    console.warn('bad payload');
    return;
  }
  if (!note.emailAddress) return;
  await getMessaging().send({
    topic: fcmTopic(note.emailAddress),
    data: { gmail: '1', h: String(note.historyId || '') },
    android: { priority: 'high', ttl: 10 * 60 * 1000 },
  });
});
