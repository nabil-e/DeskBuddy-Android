DeskBuddy — Compagnon de bureau autonome & Pont BLE Android

Projet DIY d'un compagnon de bureau interactif construit à partir de composants de récupération, piloté en arrière-plan par un smartphone Android via Bluetooth Low Energy (BLE).

Architecture matérielle

• Cerveau : BBC micro:bit V1.3B (16 Ko RAM)
• Alimentation : Boîtier 2× piles AAA (3V) (évolution prévue : batterie Li-ion 3,7V + module de charge USB-C récupérés)
• Audio (à venir) : Buzzer passif (kit Elegoo UNO R3) sur P0 et GND
• Client mobile : Micro-application Android native (Kotlin) sans dépendances tierces

Identifiants BLE (Nordic UART Service)

• Adresse MAC : DE:9C:61:F1:E6:BC
• Service UUID : 6e400001-b5a3-f393-e0a9-e50e24dcca9e
• Characteristic RX (Écriture vers micro:bit) : 6e400003-b5a3-f393-e0a9-e50e24dcca9e

Protocole de communication UART

Toutes les commandes envoyées au micro:bit sont encodées en ASCII et terminées par un saut de ligne (\n) :

Commande	Exemple	Action sur le DeskBuddy
T:HH:mm\n
	T:14:30\n	Synchronise l'horloge interne et affiche l'heure
N:Texte\n
	N:WhatsApp\n	Affiche un cœur puis fait défiler le nom de l'application
E:expr\n
	E:wink\n	Déclenche une expression temporaire (sad, wink)


Fonctionnalités de l'application Android

1. Reconnexion automatique persistante : Utilise connectGatt(..., autoConnect = true) pour se rattacher automatiquement au micro:bit dès qu'il est à portée.
2. Relais de notifications : Écoute le système via NotificationListenerService, nettoie les caractères spéciaux (ASCII) et envoie le nom de l'application source.
3. Synchronisation horaire : Met à jour l'heure automatiquement à la connexion puis à chaque heure pile (ACTION_TIME_TICK).
4. File d'attente GATT : Sérialise les écritures BLE pour éviter toute perte de paquets lors de notifications multiples.

Compilation & Installation

L'APK est compilé automatiquement dans le cloud via GitHub Actions (.github/workflows/build.yml).
1. Aller dans l'onglet Actions du dépôt et télécharger l'artifact DeskBuddy-app-debug.
2. Extraire et installer app-debug.apk sur Android.
3. Android 13+ : Aller dans Paramètres > Applications > DeskBuddy > Menu (⋮) > Autoriser les paramètres restreints.
4. Lancer DeskBuddy, accorder les permissions Bluetooth, activer l'accès aux notifications et désactiver l'optimisation de batterie pour l'application.