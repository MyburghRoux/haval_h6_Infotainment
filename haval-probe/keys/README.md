# Platform signing key

This app declares `sharedUserId="android.uid.system"`, so it must be signed with
the **same key the head unit's framework is signed with** — which we verified is
the public **AOSP platform test-key** (`recon`: cert serial `b3998086d056cffa`,
`SHA-256 C8:A2:E9:BC…2A:B8`).

Drop the keypair here (both files), then `deploy.sh` signs with them:

```
keys/platform.pk8        # private key (DER PKCS#8)
keys/platform.x509.pem   # certificate
```

## Where to get them (public, from AOSP source)

```
build/make/target/product/security/platform.pk8
build/make/target/product/security/platform.x509.pem
```

e.g. from the AOSP mirror:
```
curl -L -o keys/platform.pk8 \
  https://android.googlesource.com/platform/build/+/refs/heads/android10-release/target/product/security/platform.pk8?format=TEXT | base64 -d > keys/platform.pk8
curl -L -o keys/platform.x509.pem \
  "https://android.googlesource.com/platform/build/+/refs/heads/android10-release/target/product/security/platform.x509.pem?format=TEXT" | base64 -d > keys/platform.x509.pem
```
(verify the downloaded cert matches the serial/SHA-256 above before trusting it:
`keytool -printcert -file keys/platform.x509.pem`)

These two files are git-ignored. **Do not commit them.**

> If the on-device cert ever turns out NOT to match this public test-key, the app
> won't get `android.uid.system` and the Tier-C/D reads will be denied — that's
> itself a useful Step-1 result. Tiers A and B still work regardless.
