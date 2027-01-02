// The busiest hour of 500 shops, as screens that people open. README.md says where the numbers come from.
//
// Each virtual user is one person with an address of their shop. Screens are opened at a fixed rate, however slow the
// answers are, as by people who do not know of each other. So a server that is too slow cannot make the load smaller.
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import http from 'k6/http';
import { SharedArray } from 'k6/data';
import { Counter, Trend } from 'k6/metrics';

// Not a setting, so that nobody sends all this to a real site by mistake. Only the network of the load stack has this name.
const SITE = 'https://carservice.test:8443';
const API = `${SITE}/api/v1`;
const PASSWORD = 'cheie-dinamometrica';
const SMALL_SHOPS = 499;
const ADDRESSES = 554;
// Of screens, in a second. Each takes four requests, so this is 50 a second.
const RATE = Number(__ENV.RATE || 12.5);
// In what this run saves, so that it can be counted afterwards.
const RUN = __ENV.RUN || 'by hand';
const MINUTES = Number(__ENV.MINUTES || 5);

// Everybody signs in first, and the caches fill up. Nothing of that is counted.
const WARM_UP = __ENV.PROFILE === 'flood' ? 60 : 180;
const STEP = 90;
const phases = {
  day: [{ name: 'day', rate: RATE, seconds: MINUTES * 60, counts: true }],
  // What the plan for Phase 6 asks for. run.sh makes a backup at the beginning of the second part (ADR 0028).
  // The large shop has 100,000 jobs, some fifty times what a small repair shop has. That single operations of it take up to a
  // second, and two during a backup, is accepted and not solved.
  long: [
    { name: 'day', rate: RATE, seconds: 600, counts: true, large: 1000 },
    { name: 'day with a backup', rate: RATE, seconds: 300, counts: true, large: 2000 },
    { name: 'twice as much', rate: RATE * 2, seconds: 300 },
  ],
  ramp: [1, 2, 3, 4, 5, 6, 8, 10].map((times) => ({ name: `x${times}`, rate: RATE * times, seconds: STEP })),
  // 50 people at work. run.sh starts the attacker when the phase with so many addresses begins.
  flood: [
    { name: 'before', rate: 3, seconds: 60 },
    { name: '5 addresses', rate: 3, seconds: 90 },
    { name: 'after 5', rate: 3, seconds: 60 },
    { name: '20 addresses', rate: 3, seconds: 120 },
    { name: 'after 20', rate: 3, seconds: 120 },
  ],
}[__ENV.PROFILE || 'day'];
const breaks = ['ramp', 'flood'].includes(__ENV.PROFILE);

const shops = new SharedArray('shops', () => JSON.parse(open('/results/people.json')));

const NORMAL = [
  'sign in', 'refresh', 'today: numbers', 'today: appointments', 'today: open jobs', 'today: to call',
  'vehicles: list', 'vehicles: search', 'search everything', 'customers: list', 'customer', 'customer: vehicles', 'customer: reach', 'jobs: list', 'jobs: search',
  'vehicle', 'vehicle: timeline', 'vehicle: maintenance', 'vehicle: appointments', 'vehicle: outlook', 'vehicle: files',
  'vehicle: links', 'job', 'job: files', 'job: types', 'job: team', 'job: save', 'job: change',
  'calendar: week', 'calendar: month', 'calendar: settings', 'appointment: save', 'appointment', 'appointment: outlook', 'appointment: messages', 'customer: save', 'vehicle: save',
  'due vehicles', 'messages', 'report: 12 months', 'report: month', 'web app', 'features', 'legal text', 'phone copy',
];
// These are no normal requests: drawn, written row by row, or sent over a slow line. ADR 0013 expects up to a second of a
// processor for a PDF, and people wait longer for a file than for a page. The list of all shops is opened once a week.
const LIMITS = { 'PDF of a job': 2000, 'PDF of a vehicle': 2000, CSV: 5000, 'photo: save': 2000, 'admin: shops': 1000 };

const thresholds = { dropped_iterations: ['count<1'], checks: ['rate>0.999'], jobs_saved: ['count>=0'] };
const limit = (metric, threshold) => (thresholds[metric] = [threshold]);
for (const { name: phase, counts, large } of phases) {
  limit(`http_reqs{phase:${phase}}`, 'count>0');
  limit(`http_req_failed{phase:${phase}}`, 'rate<0.001');
  limit(`http_req_duration{phase:${phase},kind:normal}`, counts ? 'p(95)<300' : 'max>=0');
  // Separately, or the fast answers of the small shops would hide it.
  limit(`http_req_duration{phase:${phase},kind:normal,shop:large}`, counts ? 'p(95)<300' : 'max>=0');
  for (const name of [...NORMAL, ...Object.keys(LIMITS)]) {
    limit(`http_req_duration{phase:${phase},name:${name}}`, counts ? `p(95)<${LIMITS[name] ?? 300}` : 'max>=0');
    // In the few minutes of "day" the large shop opens some pages only ten times, and the 95th of a hundred is the slowest.
    limit(`http_req_duration{phase:${phase},name:${name},shop:large}`, large ? `p(95)<${LIMITS[name] ?? large}` : 'max>=0');
  }
}
if (breaks) {
  for (const { name } of phases) limit(`trouble{phase:${name}}`, 'max>=0');
  // These go on until the server breaks. That is their result and not a failure.
  for (const name of Object.keys(thresholds)) {
    thresholds[name] = [/duration|trouble/.test(name) ? 'max>=0' : /failed|checks/.test(name) ? 'rate>=0' : 'count>=0'];
  }
}
const jobsSaved = new Counter('jobs_saved');
// How many seconds after the beginning of its phase a request failed or took longer than a second.
const trouble = new Trend('trouble');

export const options = {
  insecureSkipTLSVerify: true,
  discardResponseBodies: false,
  summaryTrendStats: ['count', 'med', 'p(95)', 'p(99)', 'max'],
  thresholds,
  scenarios: {
    people: {
      executor: 'ramping-arrival-rate',
      exec: 'openScreen',
      startRate: Math.max(1, Math.round(RATE * 15)),
      // k6 takes only whole numbers.
      timeUnit: '1m',
      // Two or more people of each address. Idle ones take turns, so every shop opens the same number of screens.
      preAllocatedVUs: __ENV.PROFILE === 'flood' ? 50 : ADDRESSES * 2,
      stages: [
        { duration: `${WARM_UP}s`, target: phases[0].rate * 60 },
        ...phases.flatMap(({ rate, seconds }) => [
          { duration: '0s', target: rate * 60 },
          { duration: `${seconds}s`, target: rate * 60 },
        ]),
      ],
    },
  },
};

// Kept by each virtual user from one screen to the next.
let me;
let shop;
let session;
let copyTag;
let askedFeaturesAt = 0;
let renewBefore;

const pick = (list) => list[Math.floor(Math.random() * list.length)];
const today = new Date().toISOString().slice(0, 10);
const day = (offset) => new Date(Date.now() + offset * 86_400_000).toISOString().slice(0, 10);

function uuid() {
  return 'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16));
}

/** Its name, and for how many seconds it has lasted. */
function phaseNow() {
  let seconds = (Date.now() - exec.scenario.startTime) / 1000 - WARM_UP;
  for (const { name, seconds: length } of phases) {
    if (seconds < 0) return ['warm-up', 0];
    if (seconds < length) return [name, seconds];
    seconds -= length;
  }
  return ['end', 0];
}

const paramsOf = (name, more = {}) => ({
  ...more,
  timeout: '30s',
  headers: { Authorization: `Bearer ${session?.accessToken}`, 'Content-Type': 'application/json', ...more.headers },
  tags: { name, kind: name in LIMITS ? 'slow' : 'normal' },
});

/** What a page asks for at once. Each is a name and a path. */
function load(...pages) {
  return http.batch(pages.map(([name, path]) => ['GET', API + path, null, paramsOf(name)])).map((answer, n) => {
    check(answer, { [`${pages[n][0]}: 200`]: ({ status }) => status === 200 });
    if (answer.status !== 200 && !breaks) console.error(pages[n][0], answer.status, answer.body);
    if (answer.status !== 200 || answer.timings.duration > 1000) trouble.add(phaseNow()[1]);
    return answer;
  });
}

function send(method, name, path, body, more) {
  const answer = http.request(method, API + path, JSON.stringify(body), paramsOf(name, more));
  const fine = check(answer, { [`${name}: saved`]: ({ status }) => status >= 200 && status < 300 });
  // While the server breaks, only what nobody expects. Otherwise the terminal would be full.
  if (!fine && (!breaks || answer.status === 400)) console.error(name, answer.status, JSON.stringify(body), answer.body);
  return fine ? answer.json() : undefined;
}

function signIn() {
  const index = (exec.vu.idInTest - 1) % ADDRESSES;
  const round = Math.floor((exec.vu.idInTest - 1) / ADDRESSES);
  const isLarge = index >= SMALL_SHOPS;
  shop ??= shops[isLarge ? 0 : index + 1];
  me ??= shop.people[(isLarge ? index - SMALL_SHOPS + round * (ADDRESSES - SMALL_SHOPS) : round) % shop.people.length];
  exec.vu.metrics.tags.shop = isLarge ? 'large' : 'usual';
  renewBefore = Date.now() + 840_000;
  session = send('POST', 'sign in', '/auth/mobile/login', { email: me.email, password: PASSWORD });
}

function refresh() {
  renewBefore = Date.now() + 840_000;
  session = send('POST', 'refresh', '/auth/mobile/refresh', { refreshToken: session.refreshToken });
}

/** What a box for searching asks while somebody types: at every pause of 250 ms, for what is there by then. */
function type(name, path, text) {
  for (const length of [2, 4, text.length]) {
    load([name, `${path}${encodeURIComponent(text.slice(0, length))}`]);
    sleep(0.25);
  }
}

function wordsToFind() {
  const [, plate, customer] = pick(shop.cars);
  return pick([plate, plate, customer, customer.split(' ')[1]]);
}

const linksOf = (id) => (me.role === 'READ_ONLY' ? [] : [['vehicle: links', `/share-links?vehicleId=${id}&size=100`]]);
/** Pages on which files are added ask whether that is on, once a minute at most. */
function featuresIfOld() {
  if (Date.now() - askedFeaturesAt < 60_000) return [];
  askedFeaturesAt = Date.now();
  return [['features', '/features']];
}
const ownWork = () => (me.role === 'MECHANIC' ? `&mechanicId=${me.id}` : '');

function openJob(id) {
  const [job] = load(['job', `/service-records/${id}`]);
  if (job.status !== 200) return undefined;
  const { vehicle } = job.json();
  load(['job: files', `/attachments?vehicleId=${vehicle.id}&serviceRecordId=${id}&size=24`], ...linksOf(vehicle.id), ...featuresIfOld());
  return job.json();
}

function openAppointment(id, customer) {
  load(['appointment', `/appointments/${id}`]);
  load(
    ['appointment: outlook', `/appointments/${id}/outlook`],
    ...(customer ? [['appointment: messages', `/messages?appointmentId=${id}&customerId=${customer}&size=100`]] : []),
  );
}

// Of a hundred screens: 20 for searching, 20 about vehicles, 20 about jobs, 15 for today and the calendar, 10 about customers
// and what is due, 10 on which something is saved, 5 copies of a phone. And a few files.
const screens = {
  today: [9, () =>
    load(
      ['today: appointments', `/appointments?from=${today}&to=${today}`],
      ['today: open jobs', `/service-records?status=IN_PROGRESS&sort=SERVICE_DATE&direction=ASC&size=5${ownWork()}`],
      ['today: open jobs', `/service-records?status=DRAFT&sort=SERVICE_DATE&direction=ASC&size=5${ownWork()}`],
      ['today: numbers', '/today'],
      ...(me.role === 'MECHANIC' ? [] : [['today: to call', '/reminders?told=false&size=5']]),
    )],
  findVehicle: [12, () => type('vehicles: search', '/vehicles?size=20&q=', wordsToFind())],
  findAnything: [5, () => type('search everything', '/search?q=', wordsToFind())],
  findJob: [3, () => type('jobs: search', '/service-records?size=20&q=', pick([wordsToFind(), 'distribuție', 'baterie', 'ulei']))],
  vehicle: [15, () => {
    const [id] = pick(shop.cars);
    load(
      ['vehicle', `/vehicles/${id}`],
      ['vehicle: timeline', `/service-records?vehicleId=${id}&sort=SERVICE_DATE&direction=DESC&page=0&size=20`],
      ['vehicle: maintenance', `/vehicles/${id}/maintenance`],
      ['vehicle: appointments', `/appointments?vehicleId=${id}&from=${today}&to=${day(365)}`],
      ['vehicle: outlook', `/vehicles/${id}/outlook`],
      ['vehicle: files', `/attachments?vehicleId=${id}&size=24`],
      ...linksOf(id),
      ...featuresIfOld(),
    );
  }],
  vehicles: [5, () => load(['vehicles: list', `/vehicles?size=20&page=${pick([0, 0, 0, 1, 2])}`])],
  jobs: [8, () => load(['jobs: list', `/service-records?size=20&page=${pick([0, 0, 0, 1, 2])}${pick(['', '&status=DONE', `&from=${day(-30)}&to=${today}`])}`])],
  customer: [2, () => {
    const [, , , id] = pick(shop.cars);
    load(['customer', `/customers/${id}`], ['customer: vehicles', `/vehicles?customerId=${id}&sort=CREATED_AT&direction=DESC&page=0&size=20`]);
    load(['customer: reach', `/customers/${id}/reach`]);
  }],
  customers: [3, () => load(['customers: list', `/customers?size=20&page=${pick([0, 0, 1])}`])],
  job: [12, () => openJob(pick(shop.jobs))],
  saveJob: [5, () => {
    const [id] = pick(shop.cars);
    const [vehicle] = load(
      ['vehicle', `/vehicles/${id}`],
      ['job: types', '/job-templates?size=100'],
      ['vehicle: maintenance', `/vehicles/${id}/maintenance`],
      ...(me.role === 'OWNER' ? [['job: team', '/users?size=100']] : []),
    );
    if (vehicle.status !== 200) return;
    const key = uuid();
    const save = () => send('POST', 'job: save', '/service-records', {
      vehicleId: id,
      mechanicId: me.id,
      serviceDate: today,
      // A car that a run before this one has made has none yet.
      mileageKm: (vehicle.json('mileageKm') ?? 0) + 10,
      description: `Schimb ulei și filtre, verificat frânele (load ${RUN} ${key})`,
      status: pick(['IN_PROGRESS', 'DONE']),
      jobTemplateIds: [pick(shop.types)],
      lines: [
        { kind: 'LABOR', description: 'Manoperă', quantity: 1.5, unitPrice: 120 },
        { kind: 'PART', description: 'Ulei 5W30', quantity: 4, unitPrice: 48.5 },
        { kind: 'PART', description: 'Filtru de ulei', quantity: 1, unitPrice: 39.99 },
      ],
    }, { headers: { 'Idempotency-Key': key } });
    const saved = save();
    if (!saved) return;
    jobsSaved.add(1);
    // A phone that has lost the answer sends it again. run.sh counts afterwards whether any job is missing or there twice.
    if (Math.random() < 0.1) check(save(), { 'job: the same one again': (again) => again?.id === saved.id });
    openJob(saved.id);
  }],
  changeJob: [2, () => {
    const job = openJob(pick(shop.jobs));
    // Only owners change a job that was invoiced.
    if (!job || job.status === 'INVOICED') return;
    send('PUT', 'job: change', `/service-records/${job.id}`, {
      mechanicId: job.mechanic.id,
      serviceDate: job.serviceDate,
      mileageKm: job.mileageKm,
      description: `${job.description.slice(0, 200)}.`,
      status: 'DONE',
      lines: job.lines.map(({ kind, description, quantity, unitPrice }) => ({ kind, description, quantity, unitPrice })),
      version: job.version,
    }, { headers: { 'Idempotency-Key': uuid() } });
  }],
  appointment: [2, () => openAppointment(...pick(shop.visits))],
  calendar: [4, () =>
    load(
      pick([0, 1]) ? ['calendar: week', `/appointments?from=${day(-3)}&to=${day(3)}`] : ['calendar: month', `/appointments?from=${day(-20)}&to=${day(21)}`],
      ['calendar: settings', '/shop/settings'],
    )],
  saveAppointment: [2, () => {
    const on = day(70 + Math.floor(Math.random() * 280));
    load(['calendar: week', `/appointments?from=${on}&to=${on}`], ['calendar: settings', '/shop/settings']);
    const minutes = 8 * 60 + 15 * Math.floor(Math.random() * 32);
    const clock = (at) => `${String(Math.floor(at / 60)).padStart(2, '0')}:${String(at % 60).padStart(2, '0')}`;
    const saved = send('POST', 'appointment: save', '/appointments', {
      day: on,
      startTime: clock(minutes),
      endTime: clock(minutes + 15),
      status: 'CONFIRMED',
      mechanicId: me.id,
      vehicleId: pick(shop.cars)[0],
      notes: 'Revizie',
    }, { headers: { 'Idempotency-Key': uuid() } });
    if (saved) openAppointment(saved.id, saved.customer?.id);
  }],
  newCustomer: [1, () => {
    const customer = send('POST', 'customer: save', '/customers', { name: 'Client Nou', phone: '0722 000 111' }, { headers: { 'Idempotency-Key': uuid() } });
    const plate = `B${100 + Math.floor(Math.random() * 900)}${Array.from({ length: 3 }, () => pick('ABCDEFGHJKLMNPRSTUVWXYZ'.split(''))).join('')}`;
    if (customer) send('POST', 'vehicle: save', '/vehicles', { licensePlate: plate, brand: 'Dacia', model: 'Spring', customerId: customer.id }, { headers: { 'Idempotency-Key': uuid() } });
  }],
  due: [3, () => load(['due vehicles', '/reminders?size=20'])],
  messages: [1, () => load(['messages', '/messages?size=20'])],
  report: [1, () =>
    load(pick([['report: month', `/reports/work?from=${today.slice(0, 8)}01&to=${today}`], ['report: 12 months', `/reports/work?from=${day(-360)}&to=${today}`]]))],
  phoneCopy: [5, () => {
    const answer = http.get(`${API}/offline-copy`, paramsOf('phone copy', { headers: copyTag ? { 'If-None-Match': copyTag } : {}, responseType: 'none' }));
    check(answer, { 'phone copy: 200 or 304': ({ status }) => status === 200 || status === 304 });
    copyTag = answer.headers.Etag ?? copyTag;
  }],
  legal: [0.5, () => load(['legal text', `/legal/${pick(['TERMS', 'PRIVACY', 'DATA_PROCESSING', 'COOKIES'])}?language=${pick(['RO', 'EN'])}`])],
  webApp: [3, () => {
    const files = { tags: { name: 'web app', kind: 'normal' } };
    const page = http.get(SITE, files);
    const paths = [...page.body.matchAll(/(?:src|href)="([^"/][^"]*\.(?:js|css))"/g)].map(([, path]) => path);
    const answers = http.batch(paths.map((path) => ['GET', `${SITE}/${path}`, null, { ...files, responseType: 'none' }]));
    load(['features', '/features']);
    check(answers, { 'web app: all files': (all) => all.length > 5 && all.every(({ status }) => status === 200) });
  }],
  pdf: [0.5, () => {
    const [name, path] = pick([['PDF of a job', `/service-records/${pick(shop.jobs)}/report.pdf`], ['PDF of a vehicle', `/vehicles/${pick(shop.cars)[0]}/report.pdf`]]);
    check(http.get(API + path, paramsOf(name, { responseType: 'none' })), { 'PDF: 200': ({ status }) => status === 200 });
  }],
  csv: [0.1, () =>
    check(http.get(`${API}/exports/${pick(['customers', 'vehicles'])}.csv`, paramsOf('CSV', { responseType: 'none' })), { 'CSV: 200': ({ status }) => status === 200 })],
  // As large as the web app makes them, 2048 pixels wide.
  photo: [1, () => {
    const photo = new Uint8Array(700_000);
    photo.set([0xff, 0xd8, 0xff, 0xe0]);
    const answer = http.post(`${API}/uploads/attachments?vehicleId=${pick(shop.cars)[0]}&fileName=poza.jpg`, photo.buffer,
      paramsOf('photo: save', { headers: { 'Content-Type': 'image/jpeg', 'Idempotency-Key': uuid() } }));
    check(answer, { 'photo: saved': ({ status }) => status === 201 });
  }],
  signInAgain: [0.5, signIn],
  // The platform has one person who looks at it.
  admin: [0.1, (admin) => {
    const answer = http.get(`${API}/admin/shops?size=20`, { headers: { Authorization: `Bearer ${admin}` }, tags: { name: 'admin: shops', kind: 'slow' } });
    check(answer, { 'admin: shops: 200': ({ status }) => status === 200 });
  }],
};

const FOR_OWNERS = ['report', 'csv'];
const WRITES = ['saveJob', 'changeJob', 'saveAppointment', 'newCustomer', 'photo'];
const total = Object.values(screens).reduce((sum, [weight]) => sum + weight, 0);

function nextScreen() {
  let left = Math.random() * total;
  for (const [name, [weight]] of Object.entries(screens)) {
    left -= weight;
    if (left < 0) {
      const allowed = FOR_OWNERS.includes(name) ? me.role === 'OWNER' : !WRITES.includes(name) || me.role !== 'READ_ONLY';
      return allowed ? name : 'today';
    }
  }
  return 'today';
}

http.setResponseCallback(http.expectedStatuses({ min: 200, max: 304 }));

export function setup() {
  // run.sh waits for this.
  console.log('people begin');
  const answer = http.post(`${API}/admin/sessions`, JSON.stringify({ email: 'admin@load.test', password: PASSWORD }), {
    headers: { 'Content-Type': 'application/json' },
    tags: { name: 'admin: sign in', kind: 'slow' },
  });
  return answer.json('token');
}

export function openScreen(admin) {
  [exec.vu.metrics.tags.phase] = phaseNow();
  if (!session) {
    signIn();
    if (!session) return;
  } else if (Math.random() < 0.2 || Date.now() > renewBefore) {
    // An access token lives 15 minutes and a person opens a screen every three, so every fifth one begins with this.
    refresh();
    if (!session) return;
  }
  screens[nextScreen()][1](admin);
}

export function handleSummary({ metrics }) {
  const cell = (text) => String(text).padStart(8);
  const row = (name, metric) => {
    const { count, med, max, 'p(95)': p95, 'p(99)': p99 } = metrics[metric]?.values ?? {};
    return count ? [`${name.padEnd(28)}${cell(count)}${[med, p95, p99, max].map((ms) => cell(Math.round(ms))).join('')}`] : [];
  };
  const head = `${''.padEnd(28)}${['count', 'p50', 'p95', 'p99', 'max ms'].map(cell).join('')}`;
  const lines = [];
  for (const { name: phase, rate, seconds } of phases) {
    const requests = metrics[`http_reqs{phase:${phase}}`]?.values.count;
    if (!requests) continue;
    const errors = metrics[`http_req_failed{phase:${phase}}`].values.rate;
    lines.push(
      `${phase}: ${rate} screens and ${(requests / seconds).toFixed(0)} requests a second, ${(errors * 100).toFixed(2)} % errors`,
      head,
      ...row('all normal requests', `http_req_duration{phase:${phase},kind:normal}`),
      ...row('  in the large shop', `http_req_duration{phase:${phase},kind:normal,shop:large}`),
    );
    for (const name of breaks ? [] : [...NORMAL, ...Object.keys(LIMITS)]) {
      const metric = `http_req_duration{phase:${phase},name:${name}`;
      lines.push(...row(name, `${metric}}`), ...row('  in the large shop', `${metric},shop:large}`));
    }
    const last = metrics[`trouble{phase:${phase}}`]?.values;
    if (breaks && last?.count) lines.push(`${last.count} answers were missing or took over a second, the last one ${Math.round(last.max)} s after this began`);
    lines.push('');
  }
  const dropped = metrics.dropped_iterations?.values.count;
  if (dropped) lines.push(`${dropped} screens were not opened at all, because everybody was still waiting for an answer`);
  for (const [name, { thresholds: limits = {}, values }] of Object.entries(metrics)) {
    for (const [limitOf, { ok }] of Object.entries(limits)) {
      if (!ok && values.count !== 0) lines.push(`OVER THE LIMIT  ${name}  ${limitOf}`);
    }
  }
  const text = `\n${lines.join('\n')}\n`;
  return { stdout: text, '/results/summary.txt': text, '/results/jobs': String(metrics.jobs_saved?.values.count ?? 0) };
}
