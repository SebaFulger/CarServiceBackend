version: 2027-02-01
# Cookie-uri

CarService folosește doar ce îi trebuie ca să meargă. Nu avem cookie-uri de reclamă sau de statistică și nu te urmărim pe alte site-uri. De aceea nu te întrebăm nimic când intri pe site.

## Ce ține browserul

| Nume | Ce face | Cât rămâne |
|---|---|---|
| refresh_token (cookie) | Te ține în cont. Îl poate citi doar serverul nostru | 14 zile de la ultima folosire, cel mult 90. Dispare când ieși din cont |
| XSRF-TOKEN (cookie) | Oprește alte site-uri să facă ceva în numele tău | Până închizi browserul |
| carservice.session (memoria browserului) | Ține minte că ești în cont, ca pagina să nu întrebe degeaba serverul. Este un cod, fără numele tău | Până ieși din cont |
| carservice.unsent (memoria filei) | Ține minte pe ce pagini ai poze care nu s-au trimis încă, ca să te anunțe dacă s-au pierdut. Are codul contului tău și adresele paginilor | Până se trimit, până închizi anunțul sau până închizi fila |
| carservice.language (memoria browserului) | Limba aleasă | Până o ștergi tu din browser |
| carservice.theme (memoria browserului) | Tema deschisă sau închisă, dacă ai ales una | Până alegi din nou tema dispozitivului sau o ștergi din browser |

Cookie-urile se pun când intri în cont, sau când ai fost deja în cont. Cine doar citește site-ul nu le primește.

Aplicația de telefon nu folosește cookie-uri. Ce ține ea pe telefon scrie în politica de confidențialitate.

## Alte site-uri

?storage Pozele și documentele vin de la {storage}, prin adrese care merg 5 minute. Nu pun cookie-uri pentru noi.

?errors Când apare o eroare în pagină, un raport fără datele tale merge la {errorReports}. Nu pune cookie-uri.

Paginile nu încarcă nimic de la rețele sociale, hărți sau reclame.

## Cum le oprești

Le poți șterge sau opri din setările browserului. Fără refresh_token și XSRF-TOKEN nu poți rămâne în cont. Fără celelalte, pagina pornește cu limba browserului și cu tema dispozitivului.

[De verificat: dacă alegerea limbii și a temei poate fi păstrată fără acord, ca lucru cerut de cel care folosește site-ul.]

## Când se schimbă

Dacă vrem vreodată să numărăm vizitatorii sau să folosim alt fel de cookie-uri, te întrebăm înainte.

Întrebări: {email}. Textul în română este cel care contează. Cel în engleză este o traducere.
