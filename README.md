# HARSH PDF

Liquid Glass PDF library, reader and editor for Android 12+ (Jetpack Compose + Glasmio 0.1.6).

## APK banane ka tarika (GitHub)
1. Is folder ke **andar ki saari files** apne GitHub repo me upload karo (zip nahi, files/folders).
2. Repo → **Actions** → *Build HARSH PDF APK* → **Run workflow** (push par apne aap bhi chalta hai).
3. Run poora hone par neeche **Artifacts → HARSH-PDF-apk** download karo, `app-release.apk` install karo.
   (APK debug key se signed hai, isliye seedha install ho jaati hai.)

Agar build fail ho, Actions ka error text copy karke bhej do, main fix kar dunga.

## Pehli baar chalane par
App ek baar **“All files access”** maangti hai. Isse hi saare PDFs apne aap library me aate hain aur
delete/rename bina har baar system prompt ke chalte hain. Permission na do to bhi **Open a PDF** se
single PDF dekh/edit sakte ho.

## In-app update (GitHub)
- Workflow har push par APK banata hai. **Default branch** par push hone par wo automatically ek **GitHub Release** (`v1.1.<run number>`) banakar APK attach kar deta hai.
- App start par (aur Settings → *Check for updates now*) `github.com/harsh96483517-code/Oner-pdf` ka latest release dekhti hai. Naya version mile to popup aata hai → **Update now** → APK download → Android installer.
- Pehli baar Android "Install unknown apps" allow karne ko kahega.
- Update tabhi install hota hai jab APK usi key se signed ho: isliye `app/harsh-release.p12` repo me rehna chahiye (har build isi se sign hota hai).
  Is key ke baad pehla install fresh karna padega (purana, random debug key wala version ek baar uninstall karo).

## Naya kya hai (v1.1)
- App icon + in-app logo: aapka naya glass "Harsh" logo
- Reader zoom: GPU transform (smooth), double-tap zoom, pinch/pan; pages zoom settle hone ke baad sharp render hote hain
- Reader bottom bar: home dock jaisa glass capsule
- PDF to JPG: Tools → *PDF to JPG*, ya reader ke ⋯ menu → *Save pages as JPG…* (Pictures/HARSH PDF/<naam>)
- Home cards me poora page (kate bina), Folders ka naya iOS-Files jaisa look
- Settings: Library ⋯ menu ya Tools ke upar gear icon

## Layout
- `app/` – HARSH PDF source (`com.harsh.pdf`)
- `glasmio/` – Glasmio 0.1.6 modules (Apache-2.0, source me vendored). Ek chhota patch:
  `glasmio-icons/.../SfSymbol.kt` me `Folder`, `FolderFilled`, `WrenchScrewdriver`,
  `WrenchScrewdriverFilled` add kiye gaye (dock icons ke liye).
- `scripts/`, `licenses/`, `GLASMIO-LICENSE`, `GLASMIO-THIRD_PARTY_NOTICES.md` – Glasmio ke build/legal files

## Dependencies
- Glasmio 0.1.6 (Apache-2.0), SFCompose (Apache-2.0)
- `com.tom-roush:pdfbox-android:2.0.27.0` (Apache-2.0) – merge/split/rotate/reorder/watermark/page numbers/encrypt/annotation burn-in
- `androidx.activity:activity-compose`, `kotlinx-coroutines-android`
