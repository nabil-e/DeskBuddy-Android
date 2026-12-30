# DeskBuddy-Android

Micro-application Android native en Kotlin servant de pont Bluetooth Low Energy (BLE) en arrière-plan pour un compagnon de bureau autonome basé sur **BBC micro:bit V1.3B**.

---

## Matériel & Identifiants BLE

* **Carte cible :** BBC micro:bit V1.3B (`DE:9C:61:F1:E6:BC`)
* **Service Nordic UART :** `6e400001-b5a3-f393-e0a9-e50e24dcca9e`
* **Characteristic RX (écriture) :** `6e400003-b5a3-f393-e0a9-e50e24dcca9e`

---

## Protocole UART envoyé au micro:bit

* `T:HH:mm\n` : synchronise l'horloge interne à la connexion et à chaque heure pile.
* `N:Texte\n` : transfère le nom d'une application lors d'une notification Android.
* `E:wink\n` / `E:sad\n` : déclenche une expression temporaire.

---

## Compilation & Installation

1. La compilation de `app-debug.apk` est automatisée via **GitHub Actions** (`.github/workflows/build.yml`).
2. Téléchargez l'artifact **`DeskBuddy-app-debug`** dans l'onglet **Actions** après un build réussi.
3. Installez l'APK sur votre smartphone Android.
4. **Android 13+ :** Allez dans *Paramètres > Applications > DeskBuddy > Menu (⋮) > Autoriser les paramètres restreints*.
5. Ouvrez l'application, accordez les permissions **Bluetooth**, activez l'**accès aux notifications** et désactivez l'**optimisation de batterie**.
