// The busiest hour of 500 shops, as screens that people open. README.md says where the numbers come from.
//
// Each virtual user is one person with an address of their shop. Screens are opened at a fixed rate, however slow the
// answers are, as by people who do not know of each other. So a server that is too slow cannot make the load smaller.
import { check, sleep } from 'k6';
import exec from 'k6/execution';
import http from 'k6/http';
import { SharedArray } from 'k6/data';

const SITE = 'https://carservice.test:8443';
const API = `${SITE}/api/v1`;
const PASSWORD = 'cheie-dinamometrica';
const SMALL_SHOPS = 499;
const ADDRESSES = 554;
const RATE = Number(__ENV.RATE || 14);
const MINUTES = Number(__ENV.MINUTES || 5);

// Everybody signs in first, and the caches fill up. Nothing of that is counted.
const WARM_UP = 180;
const STEP = 90;
const phases =
  __ENV.PROFILE === 'ramp'
    ? [1, 2, 3, 4, 5, 6, 8, 10].map((times) => ({ name: `x${times}`, rate: RATE * times, seconds: STEP }))
    : [{ name: 'day', rate: RATE, seconds: MINUTES * 60 }];

const shops = new SharedArray('shops', () => JSON.parse(open('/results/people.json')));

const NORMAL = [
  'sign in', 'refresh', 'today: numbers', 'today: appointments', 'today: open jobs', 'today: to call',
  'vehicles: list', 'vehicles: search', 'search everything', 'customers: list', 'jobs: list', 'jobs: search',
  'vehicle', 'vehicle: timeline', 'vehicle: maintenance', 'vehicle: appointments', 'vehicle: outlook', 'vehicle: files',
  'vehicle: links', 'job', 'job: files', 'job: links', 'job: types', 'job: team', 'job: save', 'job: change',
  'calendar: week', 'calendar: month', 'calendar: settings', 'appointment: save', 'appointment', 'customer: save', 'vehicle: save',
  'due vehicles', 'messages', 'report: 12 months', 'report: month', 'web app',
];
// Drawn, written row by row or sent on a slow way. ADR 0013 expects up to a second of a processor for a PDF, and everybody
// waits for a file longer than for a page.
const LIMITS = { 'phone copy': 1000, 'PDF of a job': 2000, 'PDF of a vehicle': 2000, CSV: 5000, 'photo: save': 2000 };

const thresholds = { dropped_iterations: ['count<1'] };
for (const { name: phase } of phases) {
  thresholds[`http_req_failed{phase:${phase}}`] = ['rate<0.01'];
  thresholds[`http_req_duration{phase:${phase},kind:normal}`] = ['p(95)<300'];
  thresholds[`http_reqs{phase:${phase}}`] = ['count>0'];
}
if (phases.length === 1) {
  // Separately, or the fast answers of the small shops would hide it.
  thresholds['http_req_duration{phase:day,kind:normal,shop:large}'] = ['p(95)<300'];
  // One slow page among forty would not show either.
  for (const name of NORMAL) {
    thresholds[`http_req_duration{phase:day,name:${name}}`] = ['p(95)<300'];
    thresholds[`http_req_duration{phase:day,name:${name},shop:large}`] = ['p(95)<300'];
  }
  for (const name of Object.keys(LIMITS)) {
    thresholds[`http_req_duration{phase:day,name:${name}}`] = [`p(95)<${LIMITS[name]}`];
    thresholds[`http_req_duration{phase:day,name:${name},shop:large}`] = [`p(95)<${LIMITS[name]}`];
  }
} else {
  // A ramp goes on until it breaks. That is its result and not a failure.
  for (const name of Object.keys(thresholds)) {
    thresholds[name] = [name.startsWith('http_req_duration') ? 'max>=0' : name.startsWith('http_req_failed') ? 'rate>=0' : 'count>=0'];
  }
}

export const options = {
  insecureSkipTLSVerify: true,
  discardResponseBodies: false,
  summaryTrendStats: ['count', 'med', 'p(95)', 'p(99)', 'max'],
  thresholds,
  scenarios: {
    people: {
      executor: 'ramping-arrival-rate',
      exec: 'openScreen',
      startRate: Math.max(1, Math.round(RATE / 4)),
      timeUnit: '1s',
      // Two or more people of each address. Idle ones take turns, so every shop opens the same number of screens.
      preAllocatedVUs: ADDRESSES * 2,
      stages: [
        { duration: `${WARM_UP}s`, target: phases[0].rate },
        ...phases.flatMap(({ rate, seconds }) => [
          { duration: '0s', target: rate },
          { duration: `${seconds}s`, target: rate },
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

const pick = (list) => list[Math.floor(Math.random() * list.length)];
const today = new Date().toISOString().slice(0, 10);
const day = (offset) => new Date(Date.now() + offset * 86_400_000).toISOString().slice(0, 10);

function uuid() {
  return 'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16));
}

function phaseNow() {
  let seconds = (Date.now() - exec.scenario.startTime) / 1000 - WARM_UP;
  for (const { name, seconds: length } of phases) {
    if (seconds < 0) return 'warm-up';
    if (seconds < length) return name;
    seconds -= length;
  }
  return 'end';
}

const paramsOf = (name, more = {}) => ({
  ...more,
  headers: { Authorization: `Bearer ${session?.accessToken}`, 'Content-Type': 'application/json', ...more.headers },
  tags: { name, kind: name in LIMITS ? 'slow' : 'normal' },
});

/** What a page asks for at once. Each is a name and a path. */
function load(...pages) {
  return http.batch(pages.map(([name, path]) => ['GET', API + path, null, paramsOf(name)])).map((answer, n) => {
    check(answer, { [`${pages[n][0]}: 200`]: ({ status }) => status === 200 });
    return answer;
  });
}

function send(method, name, path, body, more) {
  const answer = http.request(method, API + path, JSON.stringify(body), paramsOf(name, more));
  const fine = check(answer, { [`${name}: saved`]: ({ status }) => status >= 200 && status < 300 });
  if (!fine && __ENV.DEBUG) console.error(name, answer.status, answer.body);
  return fine ? answer.json() : undefined;
}

function signIn() {
  const index = (exec.vu.idInTest - 1) % ADDRESSES;
  const round = Math.floor((exec.vu.idInTest - 1) / ADDRESSES);
  const isLarge = index >= SMALL_SHOPS;
  shop ??= shops[isLarge ? 0 : index + 1];
  me ??= shop.people[(isLarge ? index - SMALL_SHOPS + round * (ADDRESSES - SMALL_SHOPS) : round) % shop.people.length];
  exec.vu.metrics.tags.shop = isLarge ? 'large' : 'usual';
  session = send('POST', 'sign in', '/auth/mobile/login', { email: me.email, password: PASSWORD });
}

function refresh() {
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

const ownWork = () => (me.role === 'MECHANIC' ? `&mechanicId=${me.id}` : '');

function openJob(id) {
  const [job] = load(['job', `/service-records/${id}`]);
  if (job.status !== 200) return undefined;
  const { vehicle } = job.json();
  load(['job: files', `/attachments?vehicleId=${vehicle.id}&serviceRecordId=${id}&size=24`], ['job: links', `/share-links?vehicleId=${vehicle.id}&size=100`]);
  return job.json();
}

const screens = {
  today: [20, () =>
    load(
      ['today: appointments', `/appointments?from=${today}&to=${today}`],
      ['today: open jobs', `/service-records?status=IN_PROGRESS&sort=SERVICE_DATE&direction=ASC&size=5${ownWork()}`],
      ['today: open jobs', `/service-records?status=DRAFT&sort=SERVICE_DATE&direction=ASC&size=5${ownWork()}`],
      ['today: numbers', '/today'],
      ...(me.role === 'MECHANIC' ? [] : [['today: to call', '/reminders?told=false&size=5']]),
    )],
  findVehicle: [15, () => type('vehicles: search', '/vehicles?size=20&q=', wordsToFind())],
  findAnything: [5, () => type('search everything', '/search?q=', wordsToFind())],
  findJob: [3, () => type('jobs: search', '/service-records?size=20&q=', pick([wordsToFind(), 'distribuție', 'baterie', 'ulei']))],
  vehicle: [18, () => {
    const [id] = pick(shop.cars);
    load(
      ['vehicle', `/vehicles/${id}`],
      ['vehicle: timeline', `/service-records?vehicleId=${id}&sort=SERVICE_DATE&direction=DESC&page=0&size=20`],
      ['vehicle: maintenance', `/vehicles/${id}/maintenance`],
      ['vehicle: appointments', `/appointments?vehicleId=${id}&from=${today}&to=${day(365)}`],
      ['vehicle: outlook', `/vehicles/${id}/outlook`],
      ['vehicle: files', `/attachments?vehicleId=${id}&size=24`],
      ['vehicle: links', `/share-links?vehicleId=${id}&size=100`],
    );
  }],
  vehicles: [5, () => load(['vehicles: list', `/vehicles?size=20&page=${pick([0, 0, 0, 1, 2])}`])],
  jobs: [5, () => load(['jobs: list', `/service-records?size=20&page=${pick([0, 0, 0, 1, 2])}${pick(['', '&status=DONE', `&from=${day(-30)}&to=${today}`])}`])],
  customers: [3, () => load(['customers: list', `/customers?size=20&page=${pick([0, 0, 1])}`])],
  job: [8, () => openJob(pick(shop.jobs))],
  saveJob: [5, () => {
    const [id] = pick(shop.cars);
    const [vehicle] = load(
      ['vehicle', `/vehicles/${id}`],
      ['job: types', '/job-templates?size=100'],
      ['vehicle: maintenance', `/vehicles/${id}/maintenance`],
      ...(me.role === 'OWNER' ? [['job: team', '/users?size=100']] : []),
    );
    if (vehicle.status !== 200) return;
    const saved = send('POST', 'job: save', '/service-records', {
      vehicleId: id,
      mechanicId: me.id,
      serviceDate: today,
      mileageKm: vehicle.json('mileageKm') + 10,
      description: 'Schimb ulei și filtre, verificat frânele',
      status: pick(['IN_PROGRESS', 'DONE']),
      jobTemplateIds: [pick(shop.types)],
      lines: [
        { kind: 'LABOR', description: 'Manoperă', quantity: 1.5, unitPrice: 120 },
        { kind: 'PART', description: 'Ulei 5W30', quantity: 4, unitPrice: 48.5 },
        { kind: 'PART', description: 'Filtru de ulei', quantity: 1, unitPrice: 39.99 },
      ],
    }, { headers: { 'Idempotency-Key': uuid() } });
    if (saved) openJob(saved.id);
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
  calendar: [5, () =>
    load(
      pick([0, 1]) ? ['calendar: week', `/appointments?from=${day(-3)}&to=${day(3)}`] : ['calendar: month', `/appointments?from=${day(-20)}&to=${day(21)}`],
      ['calendar: settings', '/shop/settings'],
    )],
  saveAppointment: [3, () => {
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
    if (saved) load(['appointment', `/appointments/${saved.id}`]);
  }],
  newCustomer: [1, () => {
    const customer = send('POST', 'customer: save', '/customers', { name: 'Client Nou', phone: '0722 000 111' }, { headers: { 'Idempotency-Key': uuid() } });
    const plate = `B${100 + Math.floor(Math.random() * 900)}${Array.from({ length: 3 }, () => pick('ABCDEFGHJKLMNPRSTUVWXYZ'.split(''))).join('')}`;
    if (customer) send('POST', 'vehicle: save', '/vehicles', { licensePlate: plate, brand: 'Dacia', model: 'Spring', customerId: customer.id }, { headers: { 'Idempotency-Key': uuid() } });
  }],
  due: [1.5, () => load(['due vehicles', '/reminders?size=20'])],
  messages: [0.5, () => load(['messages', '/messages?size=20'])],
  report: [1.5, () =>
    load(pick([['report: month', `/reports/work?from=${today.slice(0, 8)}01&to=${today}`], ['report: 12 months', `/reports/work?from=${day(-360)}&to=${today}`]]))],
  phoneCopy: [3, () => {
    const answer = http.get(`${API}/offline-copy`, paramsOf('phone copy', { headers: copyTag ? { 'If-None-Match': copyTag } : {}, responseType: 'none' }));
    check(answer, { 'phone copy: 200 or 304': ({ status }) => status === 200 || status === 304 });
    copyTag = answer.headers.Etag ?? copyTag;
  }],
  webApp: [3, () => {
    const files = { tags: { name: 'web app', kind: 'normal' } };
    const page = http.get(SITE, files);
    const paths = [...page.body.matchAll(/(?:src|href)="([^"/][^"]*\.(?:js|css))"/g)].map(([, path]) => path);
    const answers = http.batch(paths.map((path) => ['GET', `${SITE}/${path}`, null, { ...files, responseType: 'none' }]));
    check(answers, { 'web app: all files': (all) => all.length > 5 && all.every(({ status }) => status === 200) });
  }],
  pdf: [0.7, () => {
    const [name, path] = pick([['PDF of a job', `/service-records/${pick(shop.jobs)}/report.pdf`], ['PDF of a vehicle', `/vehicles/${pick(shop.cars)[0]}/report.pdf`]]);
    check(http.get(API + path, paramsOf(name, { responseType: 'none' })), { 'PDF: 200': ({ status }) => status === 200 });
  }],
  csv: [0.1, () =>
    check(http.get(`${API}/exports/${pick(['customers', 'vehicles'])}.csv`, paramsOf('CSV', { responseType: 'none' })), { 'CSV: 200': ({ status }) => status === 200 })],
  // As large as the web app makes them, 2048 pixels wide.
  photo: [1.5, () => {
    const photo = new Uint8Array(700_000);
    photo.set([0xff, 0xd8, 0xff, 0xe0]);
    const answer = http.post(`${API}/uploads/attachments?vehicleId=${pick(shop.cars)[0]}&fileName=poza.jpg`, photo.buffer,
      paramsOf('photo: save', { headers: { 'Content-Type': 'image/jpeg', 'Idempotency-Key': uuid() } }));
    check(answer, { 'photo: saved': ({ status }) => status === 201 });
  }],
  signInAgain: [0.5, signIn],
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

export function openScreen() {
  exec.vu.metrics.tags.phase = phaseNow();
  if (!session) {
    signIn();
    if (!session) return;
  } else if (Math.random() < 0.2) {
    // An access token lives 15 minutes and a person opens a screen every three, so every fifth one begins with this.
    refresh();
    if (!session) return;
  }
  screens[nextScreen()][1]();
}

export function handleSummary({ metrics }) {
  const lines = [];
  const cell = (text, width) => String(text).padStart(width);
  const row = (name, trend) => {
    const { count, med, max, 'p(95)': p95, 'p(99)': p99 } = trend.values;
    return `${name.padEnd(34)}${cell(count, 8)}${[med, p95, p99, max].map((ms) => cell(Math.round(ms), 8)).join('')}`;
  };
  const head = `${''.padEnd(34)}${['count', 'p50', 'p95', 'p99', 'max ms'].map((text) => cell(text, 8)).join('')}`;
  const failed = [];
  for (const { name: phase, rate, seconds } of phases) {
    const all = metrics[`http_req_duration{phase:${phase},kind:normal}`];
    const reqs = metrics[`http_reqs{phase:${phase}}`];
    const errors = metrics[`http_req_failed{phase:${phase}}`];
    if (!all?.values.count) continue;
    lines.push(`${phase}: ${rate} screens and ${(reqs.values.count / seconds).toFixed(0)} requests a second, ${(errors.values.rate * 100).toFixed(2)} % errors`);
    lines.push(head, row('all normal requests', all));
    const large = metrics[`http_req_duration{phase:${phase},kind:normal,shop:large}`];
    if (large?.values.count) lines.push(row('  in the large shop', large));
    lines.push('');
  }
  if (phases.length === 1) {
    lines.push(head);
    for (const name of [...NORMAL, ...Object.keys(LIMITS)]) {
      for (const where of ['', ',shop:large']) {
        const trend = metrics[`http_req_duration{phase:day,name:${name}${where}}`];
        if (trend?.values.count) lines.push(row(where ? '  in the large shop' : name, trend));
      }
    }
  }
  for (const [name, { thresholds: limits = {}, values }] of Object.entries(metrics)) {
    for (const [limit, { ok }] of Object.entries(limits)) {
      if (!ok && (values.count ?? 1) > 0) failed.push(`OVER THE LIMIT  ${name}  ${limit}`);
    }
  }
  const dropped = metrics.dropped_iterations?.values.count ?? 0;
  const broken = dropped > 0 ? `${dropped} screens were not opened at all, because everybody was still waiting for an answer` : '';
  const text = [...lines, broken, ...failed, ''].join('\n');
  return { stdout: `\n${text}`, '/results/summary.txt': text, '/results/summary.json': JSON.stringify(metrics) };
}
