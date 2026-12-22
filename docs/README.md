# Dokumentation

- Die Enterprise Application Integration Komponente (EAI) verarbeitet Anträge aus der Verwaltung, erstellt ein XML im [xJustiz Format](https://xjustiz.justiz.de/) Format und übermittelt die Fälle einzeln über das [Behördenpostfach](https://www.bamf.de/DE/Themen/Digitalisierung/beBPo/beBPo-node.html) an die Justizverwaltung.
- Die Antragsbearbeitung erfolgt in mehreren asynchron aufeinander folgenden Schritten zwischen der EH-EAI und Fremdsystemen. Der Datenaustausch zwischen Fremdsystem und EH-EAI erfolgt per Dateiaustausch. 
- Das Bereitstellen von Eingabedateien ist Voraussetzung für den Start des nächsten Verarbeitungsschritts in der Prozesskette. 
- Die EH-EAI wird per CronJob gestartet und prüft dann jeweils das vorhandensein von Eingabedateien um ggf. einen Verarbeitungschritt in der Prozesskette zu starten.
- Die Bearbeitung lässt sich in die Schritte _Identifier_, _Einlesen_ und _Antragsbearbeitung_ mit weiteren Subschritten unterteilen : 
  - (0) Bereitstellen aller erforderlicher E-Akte Einträge für die GeschäftspartnerIds durch eine andere EAI.
  - (1) Identifier:
    - (1.1) Erstellen der Eingabedateien (A) für den _Identifier_ in einem Fremdsystem.
    - (1.2) Einlesen der Datei (A) und Start der Verarbeitung der Einzelfälle.
    - (1.3) Anlegen eines Vorgangs zum Kassenzeichen in der E-Akte der _GeschäftspartnerId_.
    - (1.4) Erstellen eines eindeutigen _Identifiers_ auf Basis des angelegten E-Akte-Vorgangs. 
    - (1.5) Ausgabe des _Identifiers_ in eine Datei (B) für die Erstellung der PDF Dokumente. Das Ausgabeformat entspricht dem Eingabeformat (A) plus dem neuen _Identifier_. 
    - (1.6) Erstellung von _PDFs_ und _Metadaten_ in einem Fremdsystem mit der Ausgabedatei (B) für (2).
  - (2) Einlesen Dokumente Antragbearbeitung:
    - (2.1) Einlesen _Metadaten_.
    - (2.2) Einlesen _PDFs_.
  - (3) Antragbearbeitung:
    - (3.1) Prüfen ob alle Eingangsinformationen pro Fall vorliegen (Antrag-Metadaten, PDF Dokumente).
    - (3.2) Erstellen xJustiz XML.
    - (3.3) Versand Justiz Nachricht.
    - (3.4) Dokumentation des Vorgangs in der E-Akte. 
- Jeglicher Datenaustausch mit Fremdsystemen erfolgt im Format Satz-Fester-Länge. Die Dateien werden über einen S3 Objektspeicher ausgetauscht.
- Für den Start des Schritts (2) müssen durch Fremdsysteme die PDFs und eine weitere Datei mit Metadaten erstellt sein.
- Die Antrags _Metadaten_ und _PDFs_ werden auf unterschiedlichen Wegen und zeitlich asynchron bereit gestellt und von der EAI aus einem jeweils eigenen S3-Bucket gelesen.
- Die Antragsfälle werden in den Schritten (1), (2) und (3) mit der Kombination _GeschäftspartnerId_, _Kassenzeichen_ eindeutig identifiziert. Für die Zuordnung der Metadaten und PDFs dient zusätzlich ein _Erstelldatum_
- Zum Logging von Verarbeitungschritten und dem Datenaustasch der Schritte (1) - (3) wird eine Datenbank genutzt.
  - Die EH-EAI dokumentiert den Stand pro Satz in einer Datenbanktabelle 'Identifier' (1.2 - 1.5).
  - Der erstellte _Identifier_ wird per Datenbank aus (1) in (3) bei Erstellung des xJustiz Dokuments übernommen.
  - Die Datenbank dient ebenfalls zur Synchronisation der Schritte (2) und (3).
  - Die Verabeitung der EAI dokumentiert für jeden einzelnen Antragsfall verschiedene erreichte 'Zustände' der Bearbeitung in eigenen Log-Tabellen. Sollte die Verarbeitung eines Falls auf einen unbekannten Fehler laufen, ist auch dieser zur Nachvollziehbarkeit dort dokumentiert.
- In (2) werden die Antrags _Metadaten_ und _PDFs_ eingelesen. Alle eingelesenen Dateien werden zur weiteren EAI Verarbeitung in der Datenbank gespeichert und zur Dokumentation / Fehlerbhandlung und einen eigenen S3 'Backup' verschoben.
- Können PDFs (über die Kombination _GeschäftspartnerId_, _Kassenzeichen_ und _Datum_) keinen Metadaten zugeordnet werden, werden sie als _nicht zuordenbar_ aussortiert.
- In (3) erfolgt nach dem vollständigen Eingang aller _Antragsdaten (Metadaten, PDFs)_ die eigentliche Verarbeitung.
- Für die Antrags Verarbeitung muss pro Antrag ein XML im [xJustiz Format](https://xjustiz.justiz.de/) erstellt werden. Dazu dient ein eigenes [xJustiz Projekt](https://github.com/it-at-m/xjustiz) das in der EAI als Maven Artefakt referenziert ist.
- Nach dem Versand an die Justiz über das [Behördenpostfach](https://www.bamf.de/DE/Themen/Digitalisierung/beBPo/beBPo-node.html) werden die versendeten Dateien pro Fall im Dokumentenmanagment System (DMS) abgelegt.
- Die EAI verhält sich wie ein Batchjob und beendet sich von alleine wenn alle Aufgaben erfüllt sind. Sie wird per Cronjob in einer Container Application Plattform gestartet.

Github-Repo: https://github.com/it-at-m/Erzwingungshaft

## Übersicht

Die EH-EAI ist Teil eines größeren Prozessablaufs bestehend aus mehreren weiteren angrenzenden Systemen. Damit der verbeitet
Erzwingungsantragsfall in angrenzenden Systemen noch identifizierbar ist, bedarf es einen eindeutigen _Identifiers_.
Insbesondere für die eingehenden Nachrichten mit der Justiz ist eine sichere Zuordnung der Nachrichten erforderlich.
Zwar ist die Behandlung von eingehenden bzw. Rückantworten nicht mehr Aufgabe der EH-EAI, mit einem _Identifier_ werden dafür aber die Voraussetzungen, Stichwort _Ende-zu-Ende Beobachtbarkeit_ geschaffen.

Die Nachfolgende Übersicht zeigt vereinfacht, wann die EH-EAI Input eines Fremdsystems voraussetzt und wann sie ein Fremdsystem aufruft. 

| Zeitachse | GeschäftspartnerID | DMS:</br>E-Akte (GeschäftspartnerID)     | DMS:</br> EH-Vorgang (Kassenzeichen)     | Identifier                            | PDF Generierung | Metadaten | Antragsbearbeitung                      | DMS:</br>Outgoing | Ausgehende Justiz Nachrichten            |
| --- | --- |-------------------------------------------|-------------------------------------------|---------------------------------------| --- | --- |-----------------------------------------|-------------------|------------------------------------------|
| Fremdsystem | <div style="text-align: center">(X)</div> | <div style="text-align: center">(X)</div> | <div style="text-align: center"></div>    | <div style="text-align: center"></div> | <div style="text-align: center">(X)</div> | <div style="text-align: center">(X)</div> | <div style="text-align: center"></div>  | <div style="text-align: center"></div> | <div style="text-align: center"></div>   |
| EH-EAI | <div style="text-align: center"></div> | <div style="text-align: center"></div>    | <div style="text-align: center">(X)</div> | <div style="text-align: center">(X)</div> | <div style="text-align: center"></div> | <div style="text-align: center"></div> | <div style="text-align: center">(X)</div> |  <div style="text-align: center">(X)</div> | <div style="text-align: center">(X)</div> | 


## Identifier (1)
Die Behandlung des Identifier (1) muss der Antragsbearbeitung (2-3) als eingeständiger (asynchroner) Prozess vorangestellt werden.

Alle relevanten Informationen zu einem _Geschäftspartner_ werden in der E-Akte des Dokumenten-Management-Sytems (DMS) dokumentiert. Für die Erzwingungshaftvorgänge wird ein eigener 
_Vorgang_ in der E-Akte des Geschäftspartners angelegt, dessen Bezeichner für die bessere Auffindbarkeit Bestandteil des _Identifiers_ ist.
Da der _Identifier_ Bestandteil der an die Justiz übermittelten amtlichen Dokumente in PDF Form ist, muss vor der Erstellung der PDFs bereits der _E-Akten Vorgang_ bekannt sein.

Der erstellte _Identifier_ wird in Tabelle 'Identifier' zusammen mit seiner _GeschäftspartnerId_, seinem _Kassenzeichen_ und der eindeutigen DMS Adresse des angelegten EH-Vorgangs persistiert. 
Auf diese Daten wird bei der Antragsbearbeitung (2-3) wieder zurückgegeriffen.
Der _Identifier_ wird in das [xJustiz XML](https://xjustiz.justiz.de/) übernommen, die DMS Adresse vereinfacht den Zugriff DMS Objekte.

## Einlesen und Antragsbearbeitung (2 - 3)
Jeder _Antragsfall_ besteht aus den Komponenten _Metadaten_ und zum Antrag gehörenden _PDF Dokumenten_.
Für eine erfolgreiche Antragsverarbeitung müssen beide Teile zur Verfügung stehen.
Die Bereitstellung beider Komponenten wird gemeinsam angestoßen, durchläuft aber unterschiedliche Verarbeitungswege, sodaß beide Teile zu unterschiedlichen Zeitpunkten zur Verfügung stehen können.
In den Dateinamen der Metadaten und der PDFs ist das _Tagesdatum_ ihrer Erstellung enthalten.
Antragsfälle mit unterschiedlichem Datum und gleicher GeschäftspartnerId und Kassenzeichen werden von der EAI als unterschiedliche Antragsfälle betrachtet.

Die EAI wird als "Batch Job" gestartet und beendet sich nach der Verarbeitung aller vorgefundenen Antragsfälle wieder.
Bei `batch.enabled=true` verarbeitet der Batch Identifier-Dateien und Antragsdaten in zwei fachlich unabhängigen
Teilabläufen. Sie laufen derzeit nacheinander; ein Fehler im Identifier-Teilablauf verhindert nicht den Import der
Metadaten und PDFs. Die Identifier-Ausgabe wird extern verarbeitet; die zugehörigen PDFs stehen erst in einem späteren
Batch-Lauf zur Verfügung. Der Batch wartet auf beide Teilabläufe und meldet ihre Fehler anschließend gemeinsam.
Im Antragsdaten-Teilablauf werden zunächst alle Metadatendateien verarbeitet. Anschließend liest er alle Seiten der
PDF-Objektliste und wartet auf die Verarbeitung jedes vorgefundenen PDFs.
Erst danach wird die Antragsbearbeitung angestoßen. Ein PDF-Import ist auch ohne neue Metadatendatei möglich.
Eine Metadatendatei mit technischem Fehler verhindert den PDF-Import in diesem Lauf. Fehlerhafte PDFs werden protokolliert;
die zugehörigen Fälle werden für diesen Lauf von der Antragsbearbeitung ausgeschlossen. Die übrigen vollständigen Anträge
werden trotzdem verarbeitet. Ist ein fehlerhaftes PDF keinem Fall zuordenbar, wird die Antragsbearbeitung vorsorglich
ausgesetzt. Ein technischer PDF-Fehler lässt den Batch fehlschlagen.
S3-Eingänge im selben Bucket müssen anhand geeigneter Präfixe eindeutig unterscheidbar sein. Während eines Batch-Laufs
werden die Eingabedateien nicht durch andere Prozesse verändert oder parallel durch einen weiteren Batch verarbeitet.
Im Batch-Modus wird die Antragsbearbeitung auch ohne neue PDFs nach dem Import gestartet; die frühere Einstellung
`batch.claim-eh-process.enabled` ist dafür nicht mehr erforderlich. `batch.pdf-consume-completion-timeout` gilt nur noch
für den Polling-Betrieb mit `batch.enabled=false`.
Die Synchronisierung der Antragsfall Komponenten für eine erfolgreiche Antragsfallverarbeitung kann auf zwei Wegen erreicht werden.
- Der EAI "Batch Job" wird erst gestart, wenn Metadaten und PDFs mit gleichem Datum vorliegen.
- Wird die EAI zu einem Zeitpunkt gestartet zu dem erst die Metadaten erstellt wurden, werden diese durch die EAI eingelesen. Stehen PDFs mit einem gleichen Datum erst bei einem folgenden EAI Start zur Verfügung, synchronisiert die EAI diese Komponenten automatisch. Die Antragsfälle können erfolgreich dem Schritt 2 übergeben werden.

Sollte der umgekehrte Fall eintreten und erst die _PDF Dokumente ohne Metadaten_ zur Verarbeitung bereit stehen, erfolgt _keine automatische Synchronisierung_. Die PDFs werden in diesem Fall durch die EAI in den Backup verschoben und als _nicht zuordenbar_ in der Datenbanktabelle _unassignable_error_ dokumentiert.
In diesem Fall können die Metadaten und PDF Dokumente des Antragfalls mit einem aktualisierten Tagesdatum neu erstellt und ihre Verarbeitung durch die EAI wiederholt werden.


![Ablauf](EAI_ABLAUF.drawio.png)


Antragsbearbeitung durchläuft verschiedene Prozessschritte die in den LogDateien dokumentiert sein können :
https://github.com/it-at-m/Erzwingungshaft/blob/vorgangsanlage/erzwingungshaft-eai/src/main/java/de/muenchen/eh/infrastructure/log/StatusProcessingType.java

## Technisches Setup

- Die Zugansgdaten zum S3 Objektspeicher und den Buckets müssen bekannt sein.
- Die Zugansgdaten zum DMS müssen bekannt sein.
- Die Zugansgdaten zum [Behördenpostfach](https://www.bamf.de/DE/Themen/Digitalisierung/beBPo/beBPo-node.html) müssen bekannt sein.
- Eine Proxy‑Konfiguration ist nicht zwingend erforderlich. Im Classpath ist eine META-INF/jax-ws-catalog.xml Datei enthalten, die bei der Instanziierung der Behördenpostfach‑Schnittstelle durch CXF nach dem JAX‑WS‑Standard lokale XSD‑Referenzen (aus META-INF/schema/*.xsd) zur Verfügung stellt.
- Bei Bedarf kann eine Proxy‑Konfiguration weiterhin in der application.yml mittels der Eigenschaft 'proxy' angegeben werden: die Implementierungsklasse ProxyConfiguration.java existiert nach wie vor und ist mit @ConfigurationProperties(prefix = "proxy") annotiert. Die XTA‑Behördenpostfach‑Schnittstelle sollte jedoch in den meisten Fällen auch ohne eine application.yml‑Proxykonfiguration dank der jax-ws-catalog.xml funktionieren.
- Datenbank Änderungen werden mit flyway verwaltet (https://github.com/it-at-m/refarch / https://refarch.oss.muenchen.de/).
- Die Maven Plugins cxf-codegen-plugin und openapi-generator-maven-plugin müssen erfolgreich durchlaufen und ihr Maven _target_ Verzeichnis dem Classpath bekannt sein.
- Zur Ausführung der Tests mit Testcontainern ist eine laufende Docker / Podman Instanz erforderlich.



### xJustiz

Die _xjustiz_ Eigenschaften fassen verschiedene Konfigurationen der XML Generierung startend von Datei Operationen bis zu Inhalten des _xJustiz XML_ zusammen.

Der [xJustiz-Standard](https://xjustiz.justiz.de/) ist ein bundesweiter Standard für den elektronischen Datenaustausch.
Der xJustiz-Standard unterliegt einer [Versionierung](https://xjustiz.justiz.de/Dokumentation_Versionen/index.php).

````
xjustiz:
  version: # Must be configured
````

#### Dateien importieren, verarbeiten, ausgeben

_xjustiz.interface.file.line-break_ konfiguriert das betriebssystemabhängigen _Read-Line_ der _Antrags-Metadaten-Datei_.

````
xjustiz:
  interface:
    file:
      line-break: \n
````

##### S3 Schnittstellen Konfiguration

Dateien importieren und exportieren (Backup) die zur Generierung des xJustiz XML erforderlich sind.

_xjustiz.interface.file.common_ ist optional und wird nur in der application.yml Konfiguration intern referenziert.

````
xjustiz:
  credentials:
    s3:
      access-key: # Must be configured
      secret-key: # Must be configured
  interface:
    file:
      common: # Can be configured example : accessKey=${xjustiz.credentials.s3.access-key}&secretKey=${xjustiz.credentials.s3.secret-key}&region=${camel.component.aws2-s3.region}&overrideEndpoint=${camel.component.aws2-s3.override-endpoint}&uriEndpointOverride=${camel.component.aws2-s3.uri-endpoint-override}
      consume: # Must be configured example : aws2-s3://eh-import-antrag?${xjustiz.interface.file.common}&prefix=ABC
      file-output: # Must be configured example : aws2-s3://eh-backup?${xjustiz.interface.file.common}
      identifier-input: # Must be configured example : aws2-s3://eh-import-antrag?${xjustiz.interface.file.common}&prefix=DEF
      identifier-output: # Must be configured example : aws2-s3://int-eheaik-exportehliste?${xjustiz.interface.file.common}
    pdf:
      consume: # Must be configured exmample : aws2-s3://eh-import-pdf?${xjustiz.interface.file.common}
      file-output: # Must be configured example : aws2-s3://eh-backup?${xjustiz.interface.file.common}
````

#### XML Generator

Die Generierung des XML im [xJustiz](https://xjustiz.justiz.de/) Standard erfolgt in einem externen Modul das in einem eigenen [xJustiz Projekt](https://github.com/it-at-m/xjustiz) entwickelt und als Spring-Boot Starter in der pom.xml eingebunden ist.

````
...
    <!-- it@m -->
    <dependency>
        <groupId>de.muenchen.oss</groupId>
        <artifactId>xjustiz-starter</artifactId>
        <version>${xjustiz.converter}</version>
    </dependency>
...    
````

Das _xjustiz-starter_ Artefakt startet eine Apache Camel Route zur Generierung des XML mit den erforderlichen Namespaces die im vorliegend Projekt einfach referenziert wird.

````
xjustiz:
  interface:
    document:
      processor: direct:xjustiz-document-processor
````

Das Artefakt _xjustiz-starter_ beinhaltet alle Klassen zur jeweiligen [xJustiz-Standard](https://xjustiz.justiz.de/) Version. Die Klassen stehen im _xjustiz-starter_ in compilierter Form zur Verfügung.
Die Klassen jeder XSD stehen in einem eigenen Java Package zur Verfügung. Damit die Klassen einer XSD zur Laufzeit gefunden werden können muss die Ablage der XSDs und Klassenpackages konfiguriert sein.
Die Werte Konfigurationsparemeter sind im [xJustiz Projekt](https://github.com/it-at-m/xjustiz) festgelegt.

````
xjustiz:
  xsd:
    path: # Must be configured.  
    generated-package-base: # Must be configured
````

Für die im Erzwingungshaft Projekt erforderliche Kommunikation mit dem xJustiz-Standard muss das Dokument _NachrichtStrafOwiVerfahrensmitteilungExternAnJustiz0500010_ als XML erstellt werden.

Mit _xjustiz-starter_ Artefakt bietet die Möglichkeit eine mit allen Inhalten komplettierte Objektinstanz des _NachrichtStrafOwiVerfahrensmitteilungExternAnJustiz0500010_ Dokuments per marshalling (Serialisierung) in ein XML zu wandeln.
Darüberhinaus stellt das _xjustiz-starter_ Artefakt auch einen _Builder_ zur Erstellung der Objektinstanz _NachrichtStrafOwiVerfahrensmitteilungExternAnJustiz0500010_ Dokuments für das nachgelagerte marshalling zur Verfügung.
Der Builder erstellt die Objektinstanz und fügt an den erforderlichen Stellen die nötigen Inhalte ein. Die Inhalte können differenziert werden in _statische_ und _dynamische_ fallbezogene Inhalte.

Unter _xjustiz.xjustiz0500straf..._ können alle _statischen_ Inhalte für den LHM Anwendungsfall _NachrichtStrafOwiVerfahrensmitteilungExternAnJustiz0500010_ konfiguriert werden.
Die _dynamischen_ Inhalte werden im Schritt 2 'Erzeuge XML Inhaltsdaten' aus den eingelesenen Sätzen der 'Antrags Medadaten Datei' ergänzt.

Der [xJustiz-Standard](https://xjustiz.justiz.de/) sieht an verschiedener Stelle die Verwendung von [xJustiz-Codelisten](https://xjustiz.justiz.de/Dokumentation_Versionen/index.php#XJustiz-Codelisten) vor.
Diese können unter _xjustiz.codelisten..._ definiert werden. Weitere Informationen dazu finden sich der Dokumentation des [xjustiz-Projekts](https://github.com/it-at-m/xjustiz).

Die Inhalte von _xjustiz.xjustiz0500straf..._ und _xjustiz.codelisten..._ dienen also der Konfiguration _NachrichtStrafOwiVerfahrensmitteilungExternAnJustiz0500010 Builders_ des [xjustiz-Projekts](https://github.com/it-at-m/xjustiz).
Wird der Builder nicht verwendet, können die Inhalte aus der application.yml des vorliegenden Projekts entfernt werden.

````
xjustiz:
  xjustiz0500straf:
    nachrichtenkopf:
      auswahl-absender-sonstige: # Must be configured
      auswahl-herstellerinformation-produkt: # Must be configured
      auswahl-herstellerinformation-produkt-name: # Must be configured
      auswahl-herstellerinformation-produkt-version: # Must be configured
    grunddaten:
      verfahrensdaten:
        beteiligung:
          organisation:
            bezeichnung-aktuell: # Must be configured
            bezeichnung-anschrift-strasse: # Must be configured
            bezeichnung-anschrift-hausnummer: # Must be configured
            bezeichnung-anschrift-plz: # Must be configured
            bezeichnung-anschrift-ort: # Must be configured
            bezeichnung-bankverbindung: # Must be configured
  codelisten:  # Example see https://github.com/it-at-m/xjustiz
    gds-rollenbezeichnung:
      current-version: # Must be configured
      kennung: # Must be configured
      codelist-versions:
        gds-rollenbezeichnung-3-5:
          betroffener: # Must be configured
          antragsteller: # Must be configured
          bussgeldempfaenger: # Must be configured
````

### Dokumenten Management System

Das Dokumenten Management System (DMS) ist über eine REST Schnittstellen EAI angebunden.
Die Openapi JSON Version der aktuell veröffentlichten REST EAI muss korrekt angegeben sein (_efile.connection.eakte-api-version_).

Unter _efile.case_file_ und _efile.fine_ sind die nötigen Angaben zum Auffinden und Einfügen der DMS Einträge zu konfigurieren.
Mit _...subject-data-values_ können die Inhalte ausgewählter Element geändert werden.

````
efile:
  connection:
    host:  # Must be configured
    scheme: # Must be configured
    port: # Must be configured
    context-path: api/
    username: # Must be configured
    password: # Must be configured
    eakte-api-version: openapi/eakte-api-v1.2.4.json
  case-file:
    aktenplan-eintrag: # Must be configured
    x-anwendung: # Must be configured
    userlogin: # Must be configured
    joboe: # Must be configured
    jobposition: # Must be configured
    objaddress: # Must be configured
    basenr: # Must be configured
    departement: # Must be configured
    km-akte-definition: # Must be configured
  fine:
    shortname: # Must be configured
    filesubj: # Must be configured
    accdef: # Must be configured
    outgoing: # Must be configured
    doctemplate: # Must be configured
    subfiletype: # Must be configured
    incattachments: # Must be configured
    eh-vorgang-definition: # Must be configured

````

### Behördenpostfach

Die Anbindung an das [Behördenpostfach](https://www.bamf.de/DE/Themen/Digitalisierung/beBPo/beBPo-node.html) erfordert die Konfiguration der XTA Schnittstelle.

Eine Proxy‑Konfiguration ist nicht zwingend erforderlich: beim Start der CXF‑basieren Behördenpostfach‑Clientinstanz wird 
die im Classpath befindliche META-INF/jax-ws-catalog.xml verwendet, so dass lokale XSD‑Kopien aus META-INF/schema/ zur 
Auflösung genutzt werden. Sollte dennoch ein Proxy erforderlich sein (z. B. Netzwerkumgebung oder Unternehmensrichtlinien), 
kann dieser entweder über Standard‑JVM System‑Properties (z. B. -Dhttp.proxyHost, -Dhttp.proxyPort) gesetzt oder in der application.yml 
unter 'proxy' konfiguriert werden. Letzteres wird von der vorhandenen ProxyConfiguration.java (annotiert mit @ConfigurationProperties(prefix = "proxy")) unterstützt. Beachte ggf. nonProxyHosts, 
wenn einige Ziele direkt erreichbar sein müssen.

Der Proxy wird als System Umgebungsvariable eingrichtet (http.proxyHost usw.). Er wird daher auch bei anderen Schnittstellen 
Initialisierungen (S3 etc.) berücksichtigt. In diesem Fall kann es nötig sein diese als _nonProxyHosts_ zu berücksichtigen.

````
proxy:
  http:
    host: # Can be configured
    port: # Can be configured
    non-proxy-hosts:
      - # Can be configured

bebpo:
  xta:
    management-port-uri: # Must be configured
    msg-boxport-uri: # Must be configured
    send-port-uri: # Must be configured
    tls:
      client-cert-keystore:
        url: # Must be configured
        store-password: # Must be configured
        type: # Must be configured
    party-identifier:
      destination: # Must be configured
      originator: # Must be configured
      type: # Must be configured
      name: # Must be configured
    message-type:
      list-uri: # Must be configured
      list-version: # Must be configured
      payload-schema: # Must be configured
      code: # Must be configured
````

### Beispielkonfiguration

````
batch:
  enabled: false
  # Only used by the polling routes when batch.enabled is false.
  pdf-consume-completion-timeout: 2000

proxy:
  http:
    host: 1.1.1.1
    port: 80
    non-proxy-hosts:
      - 127.0.0.1

spring:
  datasource:
    url: jdbc:tc:postgresql:///testdb?TC_TMPFS=/testtmpfs:rw
    username: admin
    password: admin
  jpa:
    properties:
      hibernate:
        dialect: org.hibernate.dialect.PostgreSQLDialect
  flyway:
    schemas: eh

management:
  endpoints:
    access:
      default: none

logging:
  level:
    de.muenchen.eh: DEBUG
    org:
      springframework: INFO
      apache:
        cxf:
          service: DEBUG

camel:
  main:
    tracing: false
  component:
    aws2-s3:
      override-endpoint: true
      region: local
      uri-endpoint-override: http://127.0.0.1:9000

efile:
  connection:
    host: localhost
    scheme: http
    port: 8081
    context-path: api/
    username:
    password:
    eakte-api-version: openapi/eakte-api-v1.2.5.json
  case-file:
    aktenplan-eintrag: 1234/Testakte
    x-anwendung: EH
    userlogin: test
    joboe: COO.2150.9150.1.15756
    jobposition: DocumentManager
    objaddress: COO.2150.9169.1.1632
    basenr: '0815.'
    department: 'LOL'
    km-akte-definition: COO.2150.8801.2.1055475
  fine:
    shortname: Bußgeldverfahren
    filesubj: Bussgeldbescheid
    accdef: 'Zugriffsdefinition für Schriftgutobjekte (allgemein lesbar)'
    outgoing: Ausgang
    doctemplate: 'LHM Schreiben Extern'
    subfiletype: PDF-Dokument
    incattachments: EH-Dokumente
    eh-vorgang-definition: COO.2150.8801.2.1055476

# Custom properties
xjustiz:
  version: 3.6.2
  xsd:
    path: xsd/xjustiz-x-x-x-xsd/
    generated-package-base: de.muenchen.xjustiz.generated
  credentials:
    s3:
      access-key: minioadmin
      secret-key: minioadmin
  interface:
    document:
      processor: direct:xjustiz-document-processor
    jpa:
      import: jpa
    file:
      common: accessKey=${xjustiz.credentials.s3.access-key}&secretKey=${xjustiz.credentials.s3.secret-key}&region=${camel.component.aws2-s3.region}&overrideEndpoint=${camel.component.aws2-s3.override-endpoint}&uriEndpointOverride=${camel.component.aws2-s3.uri-endpoint-override}
      consume: aws2-s3://eh-import-antrag?${xjustiz.interface.file.common}&prefix=ABC
      file-output: aws2-s3://eh-backup?${xjustiz.interface.file.common}
      identifier-input: aws2-s3://eh-import-antrag?${xjustiz.interface.file.common}&prefix=DEF
      identifier-output: aws2-s3://int-eheaik-exportehliste?${xjustiz.interface.file.common}      
    pdf:
      consume: aws2-s3://eh-import-pdf?${xjustiz.interface.file.common}
      file-output: aws2-s3://eh-backup?${xjustiz.interface.file.common}
    xta: bebpoService
  xjustiz0500straf:
    xsd:
      name: xjustiz_0500_straf_3_5.xsd
    nachrichtenkopf:
      auswahl-absender-sonstige: Stadt München
      auswahl-herstellerinformation-produkt: LHM-itM-KM15
      auswahl-herstellerinformation-produkt-name: KVUweb
      auswahl-herstellerinformation-produkt-version: 1.0
    grunddaten:
      verfahrensdaten:
        beteiligung:
          organisation:
            bezeichnung-aktuell: Landeshauptstadt München Stadtkämmerei
            bezeichnung-anschrift-strasse: Landsbergerstraße
            bezeichnung-anschrift-hausnummer: 36
            bezeichnung-anschrift-plz: 80339
            bezeichnung-anschrift-ort: München
            bezeichnung-bankverbindung: DE86 7015 0000 0000 2030 00
  codelisten:
    gds-rollenbezeichnung:
      current-version: 3.5
      kennung: urn:xoev-de:xjustiz:codeliste:gds.rollenbezeichnung
      codelist-versions:
        gds-rollenbezeichnung-3-5:
          betroffener: '040'
          antragsteller: '016'
          bussgeldempfaenger: '046'
    gds-gerichte:
      current-version: 3.6
      kennung: urn:xoev-de:xjustiz:codeliste:gds.gerichte
      codelist-versions:
        gds-gericht-3-6:
          amtsgericht-muenchen: D2601
    gds-ereignis:
      current-version: 1.11
      kennung: urn:xoev-de:xjustiz:codeliste:gds.ereignis
      codelist-versions:
        gds-ereignis-1-11:
          neueingang-e-haft: 117
        gds-ereignis-1-10:
          neueingang-e-haft: 117
    gds-sachgebiet:
      current-version: 2.3
      kennung: urn:xoev-de:xjustiz:codeliste:gds.sachgebiet
      codelist-versions:
        gds-sachgebiet-2-3:
          owi-sachen: '026'
    gds-anschriftstyp:
      current-version: 3.0
      kennung: urn:xoev-de:xjustiz:codeliste:gds.anschriftstyp
      codelist-versions:
        gds-anschriftstyp-3-0:
          tatortanschrift: '006'
          dienst-geschaeftsanschrift: '003'
    bjf-staat:
      current-version: 7.0
      kennung: urn:xoev-de:bund:bfj:codeliste:bfj.staat
      codelist-versions:
        bjf-staat-7-0:
          deutschland: '000'
    gds-geschlecht:
      current-version: 2.1
      kennung: urn:xoev-de:xjustiz:codeliste:gds.geschlecht
      codelist-versions:
        gds-geschlecht-2-1:
          unbekannt: 0
          maennlich: 1
          weiblich: 2
          divers: 3
          saechlich: 4
    gds-dokumentklasse:
      current-version: 1.4
      kennung: urn:xoev-de:xjustiz:codeliste:gds.dokumentklasse
      codelist-versions:
        gds-dokumentklasse-1-4:
          antrag-behoerde: '016'
          bescheid: '017'
          kostendokument: '017'
          verwerfung: '017'
    gds-bestandteiltyp:
      current-version: 2.4
      kennung: urn:xoev-de:xjustiz:codeliste:gds.bestandteiltyp
      codelist-versions:
        gds-bestandteiltyp-2-4:
          original: '001'
          repraesentant: '002'
    gds-aktentyp:
      current-version: 2.2
      kennung: urn:xoev-de:xjustiz:codeliste:gds.aktentyp
      codelist-versions:
        gds-aktentyp-2-2:
          bussgeldakte: '010'
    gds-aktenzeichenart:
      current-version: 2.0
      kennung: urn:xoev-de:xjustiz:codeliste:gds.aktenzeichenart
      codelist-versions:
        gds-aktenzeichenart-2-0:
          aktuell: '001'
    gds-registerzeichen:
      current-version: 3.4
      kennung: urn:xoev-de:xjustiz:codeliste:gds.registerzeichen
      codelist-versions:
        gds-registerzeichen-3-4:
          bussgeldverfahren: OWi

bebpo:
  xta:
    management-port-uri: https://my-xta-server.de/GovGateway211/management211
    msg-boxport-uri: https://my-xta-server.de/MB_XTA-WS/XTA210msgBoxPort.svc
    send-port-uri: https://my-xta-server.de/GovGateway211/send211
    tls:
      client-cert-keystore:
        url: classpath:test-dummy.p12
        store-password: changeit
        type: PKCS12

    party-identifier:
      destination: DE.ABC.9999.888
      originator: abc000-1111-2222-3333-44444444
      type: XTA_ID
      name: 'KVUE EHaft'
    message-type:
      list-uri: urn:de:bos_bremen:gov:gateway:messageTypes
      list-version: 1.0
      payload-schema: http://xoev.de/transport/xta/21
      code: XTA

````
