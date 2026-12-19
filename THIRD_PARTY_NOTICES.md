# Third-party notices

# Third-party notices

## PDFBox-Android 2.0.27.1

- Maven coordinate: `com.dineshdev:pdfbox-android:2.0.27.1`
- Project: https://github.com/idineshgovind/PdfBox-Android
- Upstream project: https://pdfbox.apache.org/
- License: Apache License 2.0
- Usage: bounded local extraction of selectable PDF text. Irminsul does not execute PDF actions, follow links, or fetch external resources. The PDF parser uses a private temporary directory and page/output limits.


## Bouncy Castle 1.87 (PDFBox-Android cryptography dependency overrides)

- Maven coordinates: `org.bouncycastle:bcprov-jdk15to18:1.87`, `org.bouncycastle:bcpkix-jdk15to18:1.87`, and `org.bouncycastle:bcutil-jdk15to18:1.87`.
- Project: https://www.bouncycastle.org/
- License: Bouncy Castle License (read in the same way as the MIT License).
- License text: https://www.bouncycastle.org/license.html
- Usage: transitive cryptographic support included by PDFBox-Android. Irminsul does not expose these APIs directly.


## Markwon 4.6.2

- Maven coordinates: `io.noties.markwon:core:4.6.2`.
- Project: https://github.com/noties/Markwon
- License: Apache License 2.0.
- Usage: local, read-only rendering of imported Markdown. The renderer does not rewrite canonical source text.
