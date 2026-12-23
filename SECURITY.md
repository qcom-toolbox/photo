# Sécurité

Signalez une faille en privé depuis l'onglet **Security → Report a vulnerability** du dépôt, pas dans un ticket public.
Seule la dernière version publiée reçoit des correctifs.

## Vérifier un APK

L'empreinte SHA-256 du certificat des versions publiques se trouve dans `signing/certificate-public.sha256` :

```sh
apksigner verify --print-certs Calques.apk
```

`signing/calques.p12` est une clé de développement volontairement publique. Elle n'autorise pas à mettre à jour
une version publique.
