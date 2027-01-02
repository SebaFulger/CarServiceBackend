version: 2027-02-01
# Data processing agreement

This agreement is between the auto repair shop, which decides what it notes about its customers (controller), and {operator}, who runs the platform CarService and keeps the data for the shop (processor, "we" for short). It is the one that article 28 of Regulation (EU) 2016/679 (GDPR) asks for, and a part of the terms of use.

## What it is about

- What we do with the data: we keep it, show it to the team of the shop, search it, make reports, send the messages that the shop has switched on, back it up and delete it.
- Why: so that the shop can keep its records and appointments and tell its customers.
- How long: as long as the account of the shop exists, and after that as "When it ends" says.
- Which data, and about whom: in annex 1.

The shop notes no data about health, religion, politics or other sensitive data in the app. If the reason for time off says something about health, it is better left out.

## What the shop does

- It has a legal reason for everything that it notes, and informs its customers.
- It ticks the consent for SMS or email only if it has got it, and takes it away when the customer takes it back.
- It answers the requests of its customers. The app gives it the buttons for that.
- It gives everyone in the team only the rights that they need.

## What we do

### As the shop asks

We use the data only as the shop asks. Its instructions are this agreement, the terms, and what its team does in the app. We do not use it for ourselves, do not sell it and do not advertise with it. We only count how many customers, vehicles, jobs and messages each shop has and how much space it uses, to keep the platform running and to stop abuse.

If a law obliges us to something else, we tell the shop before, if the law lets us. If we think that one of its instructions breaks the law, we say so at once.

### With people who keep secrets

Only the people who look after the platform reach the data, and only when they have to. They are obliged to keep it secret.

[De verificat: cum dovedim obligația de confidențialitate, dacă platforma este ținută de un singur om.]

### With security measures

We keep up the measures of annex 3. We may change them, but not for weaker ones.

### With other companies

The shop agrees that we work with the companies in annex 2. Each has a contract that obliges it to protect data in the same way. To the shop, we answer for what they do with the data.

Before we add or replace a company, we tell the owners by email. The shop can object.

[De verificat: cu câte zile înainte anunțăm, propunem 30, și ce se întâmplă dacă service-ul se opune: poate închide contul, sau altceva. Dacă forma contractelor standard ale furnizorilor ajunge pentru fiecare.]

### When a customer asks for their rights

The shop can do this by itself, in the app:

- a copy of the data about a customer, in one file that also says which photos and documents there are. These it downloads from the page of the vehicle;
- correcting data;
- stopping messages;
- erasing the customer for good, with the vehicles that they have now, and with the work, photos, documents and links of these.

When a customer is erased, a vehicle that has another owner by now stays with that one, and no longer shows who brought it in before. What the shop has written about the customer elsewhere is not found automatically: it has to be looked for and deleted by hand. A shop can erase at most 5 customers a day, so that nobody can empty an account with a stolen password. For more, it writes to us.

If a customer writes to us, we pass the request on to the shop and do not answer in its place.

### If something happens to the data

If data of a shop was lost, stolen or seen by somebody who should not have seen it, we tell the owners by email without delay after we have learned of it. We say what happened, which data and how many people it is about, as far as we know, and what we are doing. The shop decides whether it tells the authority and its customers, and we help with what we know.

[De verificat: un termen fix pentru anunț. Propunem 48 de ore.]

### Help and checks

We help the shop with information if it has to assess risks or talk to the authority. On request we give it what it needs to see that we keep to this agreement, and we accept a check by the shop or by somebody it chooses who keeps secrets. Data of other shops is not shown in a check.

[De verificat: cât de des, cu cât timp înainte și pe banii cui se face o verificare.]

## Outside of the European Union

We do not send data of customers outside of the European Union without telling the shop before, and not without the safeguards that the law asks for.

?apple Notifications for the team go through Apple. They have only the address of the phone, one sentence of ours, and the address of the page that opens, with an internal code.

?google Notifications for the team go through Google. They have only the address of the phone, one sentence of ours, and the address of the page that opens, with an internal code.

[De verificat: unde prelucrează datele fiecare firmă din Anexa 2, și dacă vreuna are acces din afara Uniunii Europene.]

## When it ends

- Before it closes the account, the shop downloads its data: customers, vehicles and work as CSV files, photos and documents from the pages of the vehicles.
- After it has closed it, nobody in the team sees anything any more. We keep the data for 30 days, in case the shop changes its mind or somebody else has closed the account.
- Then we delete the customers, vehicles, work, appointments, messages, files, the log and the accounts for good. Only internal codes with the day of the deletion stay, without names, so that we can delete them again if we put a backup back.
- They disappear from the backups within another 30 days at most.

[De verificat: dacă cele 30 de zile de așteptare după închidere sunt în regulă, sau dacă service-ul trebuie să poată cere ștergerea imediată.]

## If the terms and this agreement say different things

For data, what is written here counts. The Romanian text is the one that counts. The English one is a translation.

## Annex 1. Which data

| About whom | What |
|---|---|
| Customers of the shop | Name, phone, email, address, how they want to be contacted, consents with their dates, notes, messages they got |
| Their vehicles | Plate, VIN, brand, model, year, engine, fuel, colour, mileage, notes, when inspection, insurance and road tax expire |
| Work | Day, mileage, description, parts and labour with their prices, warranty, who did it, photos and documents |
| Appointments | Day, time, vehicle, customer, mechanic and a note. For somebody who is not in the list of customers: name and phone |
| Team of the shop | Name, email, role, work done, appointments, time off with its reason, what each of them has changed |

## Annex 2. Companies that we work with

| Who | What they do |
|---|---|
| {hosting} | Hosts the server with the database |
| {mailProvider} | Sends the emails to the team and to customers |
?storage | {storage} | Keeps photos, documents and logos |
?backups | {backups} | Keeps encrypted copies of the database and cannot read them |
?sms | SMSAPI (LINK Mobility Poland, Poland) | Sends the SMS to customers |
?apple | Apple | Brings notifications to the phones of the team |
?google | Google (Firebase Cloud Messaging) | Brings notifications to the phones of the team |
?errors | {errorReports} | Gets where in the program an error happened, without data from the app |

## Annex 3. Security measures

### Who gets to the data

- Each shop is kept apart in the database. An account of another shop gets the same answer as for something that does not exist.
- There are three roles: owner, mechanic and read-only. Rights are checked with every request.
- Passwords have at least the length that the app asks for, are checked against known leaks, and are kept only as a fingerprint (bcrypt). After several wrong passwords, signing in stops for a while.
- When somebody is removed from the team, all their devices are signed out. When they change their password, their other devices are.
- Erasing for good, closing the account and changing the email ask for the password again.
- The administrator of the platform has a separate account, which sees only the names of shops, their state, and numbers. Only the people who look after the platform reach the server.

### How data travels and rests

- Everything that travels between app, server and providers is encrypted (TLS).
- The database cannot be reached from the internet.
- Photos and documents are opened by addresses that work for 5 minutes. Place and camera are taken out of photos.
- On the phone, the copy for work without a signal is encrypted and gets into no backup of the phone.
- Links that customers get have a long code, which we keep only as a fingerprint.

[De verificat: dacă discul serverului este criptat de firma de găzduire. Se completează când este aleasă.]

### So that nothing is lost

- The database is saved at least once a day. We check that each copy can be read. Copies disappear after 30 days at most.
?backups - The copies are also sent to another company, encrypted. The key is not on the server.
- After a copy has been put back, whoever was erased, had stopped the messages or had lost access stays so, if the database from before can still be read.

### So that we learn what happened

- The log of the shop says who changed or deleted something, and who downloaded the files with data. It cannot be changed from the app. It has no names, phones or plates of customers in it, except for what somebody writes as a reason.
- Technical logs have no names, emails, plates, searches, passwords or whole internet addresses.

### How we make the app

- Every version passes automatic tests, among them some that try to reach the data of another shop.
- The software that we use is checked automatically for known security problems.
- Too many requests from one address are refused, so that an attack does not stop the app for the others.
