package de.garagentor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.widget.Toast;
import java.util.*;

/** Remembers which SIM card opens the garage door, so Android does not ask on every call. */
final class Sim {
    static final String READ = "android.permission.READ_PHONE_STATE";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("config", 0); }

    static boolean allowed(Context c) { return c.checkSelfPermission(READ) == PackageManager.PERMISSION_GRANTED; }

    static String key(PhoneAccountHandle h) { return h.getComponentName().flattenToString() + "|" + h.getId(); }

    /** Active SIM cards with their Android names, in system order. */
    static LinkedHashMap<PhoneAccountHandle, String> cards(Context c) {
        LinkedHashMap<PhoneAccountHandle, String> out = new LinkedHashMap<>();
        if (!allowed(c)) return out;
        try {
            TelecomManager tm = c.getSystemService(TelecomManager.class);
            for (PhoneAccountHandle h : tm.getCallCapablePhoneAccounts()) {
                PhoneAccount a = tm.getPhoneAccount(h);
                if (a == null || !a.hasCapabilities(PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION)) continue;
                String name = a.getLabel() == null ? "" : a.getLabel().toString().trim();
                String more = a.getShortDescription() == null ? "" : a.getShortDescription().toString().trim();
                if (name.isEmpty()) name = "SIM-Karte " + (out.size() + 1);
                out.put(h, more.isEmpty() || more.equals(name) ? name : name + " · " + more);
            }
        } catch (RuntimeException ignored) { }
        return out;
    }

    /** Index of the only name containing "privat", otherwise -1. Never guesses. */
    static int privateIndex(List<String> names) {
        int found = -1;
        for (int i = 0; i < names.size(); i++) if (names.get(i).toLowerCase(Locale.GERMAN).contains("privat")) {
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }

    static PhoneAccountHandle chosen(Context c) {
        LinkedHashMap<PhoneAccountHandle, String> cards = cards(c);
        String saved = prefs(c).getString("sim", "");
        for (PhoneAccountHandle h : cards.keySet()) if (key(h).equals(saved)) return h;
        // A saved card that is gone must be chosen again, not replaced silently.
        if (!saved.isEmpty() && cards.size() > 1) return null;
        List<PhoneAccountHandle> handles = new ArrayList<>(cards.keySet());
        if (handles.size() == 1) return handles.get(0);
        int i = privateIndex(new ArrayList<>(cards.values()));
        return i < 0 ? null : handles.get(i);
    }

    static String label(Context c) {
        PhoneAccountHandle h = chosen(c);
        String name = h == null ? null : cards(c).get(h);
        return name == null ? "noch nicht gewählt" : name;
    }

    static void choose(Activity a, Runnable then) {
        LinkedHashMap<PhoneAccountHandle, String> cards = cards(a);
        if (cards.isEmpty()) {
            Toast.makeText(a, "Keine SIM-Karte gefunden – Berechtigung Telefon prüfen", Toast.LENGTH_LONG).show();
            return;
        }
        List<PhoneAccountHandle> handles = new ArrayList<>(cards.keySet());
        new AlertDialog.Builder(a).setTitle("SIM-Karte für das Garagentor")
            .setItems(cards.values().toArray(new String[0]), (d, i) -> {
                prefs(a).edit().putString("sim", key(handles.get(i))).apply();
                then.run();
            }).setNegativeButton("Abbrechen", null).show();
    }

    /** Asks once if the card is not clear, then continues. */
    static void ensure(Activity a, Runnable then) {
        if (cards(a).size() > 1 && chosen(a) == null) choose(a, then); else then.run();
    }

    static boolean inCall(Context c) {
        if (allowed(c)) try { return c.getSystemService(TelecomManager.class).isInCall(); } catch (RuntimeException ignored) { }
        int mode = c.getSystemService(AudioManager.class).getMode();
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION;
    }

    /** Dials directly with the chosen card. Without one, Android shows its own selection. */
    static void dial(Context c, String number) {
        Bundle extras = new Bundle();
        PhoneAccountHandle h = chosen(c);
        if (h != null) extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h);
        c.getSystemService(TelecomManager.class).placeCall(Uri.fromParts("tel", number, null), extras);
    }
}
