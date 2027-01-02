version: 2027-02-01
# Politica de confidențialitate

Aici scrie ce date ajung la CarService, de ce, cine le mai primește și cât timp rămân. Nu vindem date, nu facem reclame și nu urmărim pe nimeni.

## Cine răspunde de date

Platforma este ținută de {operator}, CUI {taxId}, {registry}, {address}. Ne poți scrie la {email}.

Sunt două feluri de date:

- Conturile oamenilor care folosesc aplicația. Pentru ele răspundem noi.
- Ce scrie un service despre clienții, mașinile și lucrările lui. Pentru ele răspunde service-ul. Noi doar le păstrăm pentru el, după regulile din acordul de prelucrare a datelor.

[De verificat: dacă împărțirea este corectă și pentru datele angajaților service-ului, de exemplu cine ce a lucrat și zilele libere. Dacă avem nevoie de un responsabil cu protecția datelor.]

## Dacă ești clientul unui service

Service-ul care folosește CarService poate nota despre tine: numele, telefonul, emailul, adresa, cum vrei să fie contactat, ce ai acceptat să primești și note. Despre mașină: numărul, seria de șasiu, marca, modelul, anul, motorul, combustibilul, culoarea, kilometrii, note, când expiră ITP-ul, RCA-ul și rovinieta. Mai poate nota lucrările cu prețurile lor, programările, poze și documente.

- Datele le are service-ul de la tine sau din ce a lucrat la mașină.
- Ca să le vezi, să le corectezi sau să le ștergi, vorbește cu service-ul. Aplicația îi dă un buton pentru o copie a datelor tale și unul pentru ștergerea definitivă. Dacă ne scrii nouă, îi trimitem service-ului cererea ta.
- Primești mesaje doar dacă service-ul a notat că ești de acord. Fiecare mesaj are un link care le oprește pe toate, fără cont.
- Un mesaj are numele și telefonul service-ului, numărul mașinii și despre ce este vorba. Numele tău nu apare în el.
- Dacă ai primit un link cu istoricul mașinii, îl poate deschide oricine are linkul. Arată mașina, lucrările terminate și prețurile, fără numele tău. Service-ul alege cât merge, cel mult 90 de zile, și îl poate opri oricând.

## Ce date avem despre cine folosește aplicația

| Ce | De ce | Temei |
|---|---|---|
| Nume, email, rol în service | Ca să intri în cont și ca echipa să știe cine a lucrat | Contractul cu service-ul [De verificat: temeiul pentru angajați] |
| Parola, doar ca amprentă din care nu se poate citi | Ca să intri în cont | Contractul |
| Datele service-ului: nume, CUI, telefon, email, site, adresă, siglă | Ca să apară pe rapoarte și în mesaje | Contractul |
| Emailul celui care cere un cont sau este invitat | Ca să trimitem linkul | Pași înainte de contract, interes legitim pentru invitații [De verificat: temeiul] |
| Când ai intrat în cont și de pe ce fel de dispozitiv: web sau telefon | Ca să poți fi scos din cont peste tot | Interes legitim: siguranța contului |
| Jurnalul service-ului: cine, ce a schimbat, când | Ca proprietarul să vadă ce s-a întâmplat | Interes legitim al service-ului [De verificat: temeiul] |
| Cine a acceptat termenii și când | Ca să putem dovedi contractul | Contractul, interes legitim |
| Jurnalul tehnic al serverului: ora, pagina cerută fără căutarea din ea, răspunsul și adresa de internet fără ultima parte | Ca să găsim greșeli și atacuri | Interes legitim: siguranța platformei |
| Ce ne scrii pe email | Ca să îți răspundem | Interes legitim |
| Adresa telefonului pentru notificări, dacă le-ai pornit | Ca să te anunțăm de o lucrare sau o programare | Acordul tău |

Fără nume, email și parolă nu se poate face un cont. Restul îl completezi dacă vrei.

Adresa ta de internet întreagă o ține serverul doar în memorie, cât numără cererile, ca nimeni să nu blocheze platforma. Nu o scriem nicăieri.

Când îți alegi o parolă, verificăm dacă a apărut într-o scurgere de date. Trimitem serviciului Have I Been Pwned doar primele cinci semne ale unei amprente a parolei, niciodată parola sau emailul.

Nicio hotărâre despre tine nu este luată automat de un calculator. Datele despre când expiră un act sau când se apropie o lucrare sunt doar calcule pentru service.

## Cine mai primește date

Firmele de mai jos lucrează pentru noi sau sunt folosite de aplicație. Fiecare primește doar ce îi trebuie.

| Cine | Ce primește | De ce |
|---|---|---|
| {hosting} | Tot ce este în aplicație, pe serverul nostru | Găzduiește serverul |
| {mailProvider} | Adresele de email și textul emailurilor | Trimite emailurile |
?storage | {storage} | Pozele, documentele și siglele. Vede și adresa de internet a celui care le deschide | Păstrează fișierele |
?backups | {backups} | Copii ale bazei de date, criptate cu o cheie pe care nu o are | Păstrează copiile de siguranță |
?sms | SMSAPI (LINK Mobility Poland, Polonia) | Numărul clientului și textul SMS-ului: numele și telefonul service-ului, numărul mașinii, despre ce este vorba și linkul de oprire, cu un cod al mesajului | Trimite SMS-urile |
?apple | Apple | Adresa telefonului pentru notificări, una dintre propozițiile noastre și adresa paginii care se deschide, cu un cod intern. Fără nume, număr de mașină sau oră | Trimite notificările pe iPhone |
?google | Google (Firebase Cloud Messaging) | Adresa telefonului pentru notificări, una dintre propozițiile noastre și adresa paginii care se deschide, cu un cod intern. Fără nume, număr de mașină sau oră | Trimite notificările pe Android |
?errors | {errorReports} | Locul din program unde a apărut o eroare, versiunea și ora, fără ce ai scris și fără numele tău. Vede și adresa de internet de la care vine raportul | Ne ajută să reparăm greșeli |

Cine ține platforma vede din zona de administrare doar numele service-urilor, dacă sunt active, când a intrat ultima dată cineva și numere: câți clienți, câte mașini, câte mesaje. Nu vede de acolo clienți, mașini sau lucrări. Persoana care îngrijește serverul poate ajunge la baza de date, pentru reparații și restaurări.

Mai dăm date doar dacă ne obligă legea.

## Aplicația de Android și Google

Pe Android, componenta de sistem care afișează paginile (WebView) întreabă singură adresa content-autofill.googleapis.com ce fel de câmpuri are un formular, ca să poată completa un manager de parole. După descrierea publică, trimite o descriere a formularului, nu ce ai scris în el. Conținutul este criptat și nu l-am putut citi. Nu noi trimitem această întrebare și nu știm un mod de a o opri fără să stricăm managerele de parole.

Numerele de mașină și seriile de șasiu citite cu camera se citesc pe telefon. Poza nu pleacă nicăieri și se șterge imediat.

## În afara Uniunii Europene

Serverul și fișierele sunt la firmele numite mai sus.

?apple Apple poate prelucra adresa pentru notificări și în afara Uniunii Europene.

?google Google poate prelucra adresa pentru notificări și în afara Uniunii Europene.

[De verificat: pe ce temei pleacă datele la Apple și Google în afara Uniunii Europene, dacă ei sunt împuterniciți sau operatori, și unde prelucrează fiecare dintre ceilalți furnizori.]

## Cât timp rămân datele

| Ce | Cât |
|---|---|
| Clienți, mașini, lucrări, fișiere | Până le șterge service-ul, sau până la 30 de zile după ce își închide contul |
| O mașină, o lucrare sau o programare pe care service-ul o șterge | Nu se mai vede, dar rămâne în baza de date până este șters definitiv clientul sau service-ul |
| Un fișier șters | 30 de zile. Dacă este șters definitiv clientul, imediat |
| Numele și telefonul dintr-o programare fără mașină în aplicație, și motivul unei zile libere | 30 de zile după ziua respectivă |
| O zi liberă ștearsă | Dispare imediat |
| Lista mesajelor trimise clienților, cu adresa, fără text | 24 de luni |
| Contul unui om din echipă | Până și-l șterge. Dacă îl scoate proprietarul, numele și emailul rămân la service, ca să se știe cine a lucrat |
| Jurnalul service-ului | Cât există service-ul |
| Dovada că s-au acceptat termenii | Cât există service-ul [De verificat: dacă trebuie păstrată mai mult] |
| O sesiune de lucru | Cel mult 90 de zile, 14 dacă nu intri. Se șterge în noaptea de după |
| Cererea pentru un cont nou | 48 de ore, apoi se șterge noaptea |
| Ce ne scrii pe email | [De verificat: cât păstrăm corespondența. Propunem un an] |
| O invitație | Până este acceptată sau retrasă, ori 30 de zile după ce expiră |
| Emailurile trimise de aplicație despre conturi | O zi după trimitere, sau după ce am renunțat să le mai trimitem |
| Linkul cu istoricul unei mașini | Până expiră sau este oprit |
| Jurnalul tehnic al serverului | Până îl înlocuiesc rânduri mai noi, și cel mult până la următoarea versiune a aplicației [De verificat: dacă trebuie un termen fix] |
| Copiile de siguranță | Cel mult 30 de zile |

După ce cineva este șters definitiv, păstrăm codul lui intern și ziua, fără nume. Dacă trebuie să punem la loc o copie de siguranță, îl ștergem din nou cu acest cod, cât timp baza de date dinainte mai poate fi citită. Dacă s-a pierdut cu tot cu server, întrebăm service-urile pe cine au șters între timp.

## Ce rămâne pe telefon și în browser

Aplicația de telefon ține o copie criptată a datelor de care ai nevoie fără semnal. Dispare când ieși din cont, sau când deschizi aplicația după 72 de ore fără legătură cu serverul. Ce nu s-a trimis încă rămâne până pleacă sau renunți la el. Pe un telefon folosit și de alții se șterge după 30 de zile în care nu ai mai scris nimic acolo. O poză abia făcută sau un PDF dat altei aplicații stă pentru scurt timp necriptat, cel mult până la următoarea pornire a aplicației. Nimic nu intră în copiile de siguranță ale telefonului.

Ce ține browserul scrie pe pagina despre cookie-uri.

Când adaugi o poză, aplicația o desenează din nou, mai mică. Locul și aparatul cu care a fost făcută nu ajung la noi. Documentele PDF se trimit așa cum sunt.

## Cum le păzim

Datele circulă criptat. Fiecare service vede doar datele lui. Parolele nu pot fi citite nici de noi. Măsurile sunt descrise în anexa acordului de prelucrare a datelor.

## Drepturile tale

Ai dreptul să vezi datele despre tine, să ceri să fie corectate, șterse sau folosite mai puțin, să primești o copie pe care o poți muta în altă parte, să te opui și să îți retragi acordul oricând.

- Numele, emailul și parola le schimbi în „Cont”. Tot acolo îți ștergi contul.
- Dacă nu mai ai aplicația, pagina „Cum îți ștergi contul” îți arată pașii.
- Pentru orice altceva scrie-ne la {email}. Răspundem în cel mult o lună.

Dacă nu ești mulțumit, te poți plânge la Autoritatea Națională de Supraveghere a Prelucrării Datelor cu Caracter Personal, B-dul G-ral. Gheorghe Magheru 28-30, sector 1, București, www.dataprotection.ro.

## Când se schimbă

Versiunea și ziua ei sunt pe această pagină. Dacă schimbăm ceva important, anunțăm proprietarii service-urilor pe email sau în aplicație.

Textul în română este cel care contează. Cel în engleză este o traducere.
