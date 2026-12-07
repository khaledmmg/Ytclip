# Development signing key

`ytclip-dev.p12` is a self-signed development key (alias `ytclip`, password `ytclip-dev`). The release
build signs the APK with it when no key of your own is configured, because Android refuses to install an
unsigned package.

It is public: anyone who can read this repository can build an APK that Android would accept as an update
to YtClip. Use it for testing only.

For a real release, create your own key and keep it private:

```bash
keytool -genkeypair -v -keystore ytclip-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias ytclip
```

Then add it to the repository as the `YTCLIP_KEYSTORE_BASE64` secret together with
`YTCLIP_KEYSTORE_PASSWORD`, `YTCLIP_KEY_ALIAS` and `YTCLIP_KEY_PASSWORD` (see the README). The
**Build APK** workflow uses those secrets when they are set. An APK signed with your own key cannot
update one signed with the development key: uninstall YtClip once before switching.
