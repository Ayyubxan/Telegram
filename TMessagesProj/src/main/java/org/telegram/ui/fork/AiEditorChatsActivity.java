package org.telegram.ui.fork;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AiTonesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.tl.TL_aicompose;
import org.telegram.ui.Components.AIEditorAlert;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AiAlways;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.habits.HabitUi;
import org.telegram.ui.habits.HabitsSettingsBase;

import java.util.ArrayList;

/**
 * FORK MOD: Settings → Mods → AI Editor chats — every chat where the AI Editor's "Always use in this chat" is on, in one
 * list: what each one does (Fix / Translate / Style), open the chat, turn it off, or add a chat with Fix.
 * Translate and Style are picked in the chat's own AI Editor (they need a language / tone).
 */
public class AiEditorChatsActivity extends HabitsSettingsBase implements NotificationCenter.NotificationCenterDelegate {
    private static final int ID_ADD = 1, ID_STYLE_CREATE = 2, ID_VOICE_DEFAULT = 3;
    private static final int ID_CHAT_BASE = 1000, ID_STYLE_BASE = 3000;
    private final ArrayList<Long> shown = new ArrayList<>();
    private final ArrayList<TL_aicompose.TL_aiComposeTone> styles = new ArrayList<>();

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.loadedAiComposeTones);
        final AiTonesController tc = getMessagesController().getTonesController();
        tc.load();
        tc.request(); // fresh from the server: styles made or saved on another device
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.loadedAiComposeTones);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.loadedAiComposeTones && listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected CharSequence getTitle() {
        return "AI Editor";
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listView != null && listView.adapter != null) listView.adapter.update(true);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final int account = getCurrentAccount();
        shown.clear();
        shown.addAll(AiAlways.dialogs(account));
        if (shown.isEmpty()) {
            items.add(UItem.asShadow("No chats yet. In a chat, open the AI Editor and turn on \"Always use in this chat\", or add one here."));
        } else {
            items.add(UItem.asHeader("Always on"));
            for (int i = 0; i < shown.size(); i++) {
                final long did = shown.get(i);
                items.add(UItem.asButton(ID_CHAT_BASE + i, title(did), AiAlways.describe(AiAlways.get(account, did))));
            }
        }
        items.add(UItem.asButton(ID_ADD, "Add chat with Fix").accent());
        items.add(UItem.asShadow("Every message you send in these chats is rewritten by Telegram's AI first. Translate and Style need a language or a tone: choose them in the chat's AI Editor."));

        // Voice: dictated text goes through the chat's setting, or this default when the chat has none
        final AiAlways.Setting voice = AiAlways.voiceDefault(account);
        items.add(UItem.asHeader("Voice messages"));
        items.add(UItem.asButton(ID_VOICE_DEFAULT, "Default style for voice", voice == null ? "Off" : AiAlways.describe(voice)));
        items.add(UItem.asShadow("Text you dictate goes through the chat's own setting above; in chats without one, through this style."));

        // Styles: the user's own and saved tones (Telegram's built-in ones aren't editable)
        styles.clear();
        for (TL_aicompose.AiComposeTone t : getMessagesController().getTonesController().tones) {
            if (t instanceof TL_aicompose.TL_aiComposeTone) styles.add((TL_aicompose.TL_aiComposeTone) t);
        }
        items.add(UItem.asHeader("Styles"));
        for (int i = 0; i < styles.size(); i++) {
            final TL_aicompose.TL_aiComposeTone t = styles.get(i);
            items.add(UItem.asButton(ID_STYLE_BASE + i, TextUtils.isEmpty(t.title) ? "Style" : t.title, t.creator ? "Yours" : "Saved"));
        }
        items.add(UItem.asButton(ID_STYLE_CREATE, "Create style").accent());
        items.add(UItem.asShadow("Your styles can be edited or deleted; saved ones (added from a link) can be removed from your list."));
    }

    private String title(long did) {
        final MessagesController mc = getMessagesController();
        if (did == getUserConfig().getClientUserId()) return LocaleController.getString(R.string.SavedMessages);
        if (DialogObject.isEncryptedDialog(did)) {
            final TLRPC.EncryptedChat ec = mc.getEncryptedChat(DialogObject.getEncryptedChatId(did));
            final TLRPC.User u = ec != null ? mc.getUser(ec.user_id) : null;
            return "🔒 " + (u != null ? UserObject.getUserName(u) : String.valueOf(did));
        }
        if (did > 0) {
            final TLRPC.User u = mc.getUser(did);
            if (u != null) return UserObject.getUserName(u);
        } else {
            final TLRPC.Chat c = mc.getChat(-did);
            if (c != null) return c.title;
        }
        return String.valueOf(did);
    }

    private void openChat(long did) {
        final Bundle args = new Bundle();
        if (DialogObject.isEncryptedDialog(did)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(did));
        } else if (did > 0) {
            args.putLong("user_id", did);
        } else {
            args.putLong("chat_id", -did);
        }
        presentFragment(new ChatActivity(args));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        final int account = getCurrentAccount();
        if (item.id >= ID_CHAT_BASE && item.id - ID_CHAT_BASE < shown.size()) {
            final long did = shown.get(item.id - ID_CHAT_BASE);
            final String name = title(did);
            new AlertDialog.Builder(getContext(), getResourceProvider())
                .setTitle(name)
                .setItems(new CharSequence[]{"Open chat", "Turn off"}, (d, which) -> {
                    if (which == 0) {
                        openChat(did);
                    } else {
                        HabitUi.confirm(this, null, "Stop rewriting messages in " + name + "?", "Turn off", true, () -> {
                            AiAlways.set(account, did, null);
                            listView.adapter.update(true);
                        });
                    }
                })
                .show();
            return;
        }
        if (item.id >= ID_STYLE_BASE && item.id - ID_STYLE_BASE < styles.size()) {
            final TL_aicompose.TL_aiComposeTone tone = styles.get(item.id - ID_STYLE_BASE);
            final AiTonesController tc = getMessagesController().getTonesController();
            if (tone.creator) {
                // the editor itself offers Delete when editing
                new AIEditorAlert.CreateAiStyleAlert(getContext(), getResourceProvider())
                    .setEditing(tone)
                    .setOnToneEdited(t -> {
                        if (t instanceof TL_aicompose.TL_aiComposeTone) tc.edit((TL_aicompose.TL_aiComposeTone) t);
                        listView.adapter.update(true);
                    })
                    .show();
            } else {
                HabitUi.confirm(this, tone.title, "Remove this saved style from your list?", "Remove", true, () -> {
                    tc.unsave(tone);
                    listView.adapter.update(true);
                });
            }
            return;
        }
        if (item.id == ID_VOICE_DEFAULT) {
            final ArrayList<TL_aicompose.AiComposeTone> tones = new ArrayList<>(getMessagesController().getTonesController().tones);
            final CharSequence[] names = new CharSequence[2 + tones.size()];
            names[0] = "Off";
            names[1] = LocaleController.getString(R.string.AIEditorTabFix);
            for (int i = 0; i < tones.size(); i++) {
                final String t = tones.get(i).title;
                names[2 + i] = TextUtils.isEmpty(t) ? "Style" : t;
            }
            new AlertDialog.Builder(getContext(), getResourceProvider())
                .setTitle("Default style for voice")
                .setItems(names, (d, which) -> {
                    if (which == 0) AiAlways.setVoiceDefault(account, null);
                    else if (which == 1) AiAlways.setVoiceDefault(account, AiAlways.fix());
                    else AiAlways.setVoiceDefault(account, AiAlways.style(tones.get(which - 2)));
                    listView.adapter.update(true);
                })
                .show();
            return;
        }
        if (item.id == ID_STYLE_CREATE) {
            final AiTonesController tc = getMessagesController().getTonesController();
            new AIEditorAlert.CreateAiStyleAlert(getContext(), getResourceProvider())
                .setOnToneCreated(t -> {
                    tc.add(t);
                    listView.adapter.update(true);
                    HabitUi.toastSuccess(this, "Style created");
                })
                .show();
            return;
        }
        if (item.id == ID_ADD) {
            final Bundle args = new Bundle();
            args.putBoolean("onlySelect", true);
            args.putBoolean("allowGlobalSearch", false);
            args.putBoolean("resetDelegate", false);
            final DialogsActivity activity = new DialogsActivity(args);
            activity.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
                if (!dids.isEmpty()) {
                    final long did = dids.get(0).dialogId;
                    if (AiAlways.get(account, did) == null) {
                        AiAlways.set(account, did, AiAlways.fix());
                        HabitUi.toastSuccess(this, "Fix is on in " + title(did));
                    } else {
                        HabitUi.toast(this, title(did) + " already has a setting");
                    }
                    listView.adapter.update(true);
                }
                fragment.finishFragment();
                return true;
            });
            presentFragment(activity);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
