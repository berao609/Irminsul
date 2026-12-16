# Third-party notices

Irminsul includes the following direct runtime dependency for bounded, local-only HTML parsing.

## jsoup 1.24.1

- Maven coordinate: `org.jsoup:jsoup:1.24.1`
- Project: https://jsoup.org/
- Source: https://github.com/jhy/jsoup
- License: MIT
- Usage: static HTML DOM parsing only. Irminsul does not use jsoup network connections, URL resolution, remote resource loading, or link following.

Copyright (c) 2009-2026 Jonathan Hedley <https://jsoup.org/>

The MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.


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
