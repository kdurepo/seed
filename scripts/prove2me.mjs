import fs from 'node:fs';
import { setTimeout as sleep } from 'node:timers/promises';

const api = 'https://prove2.me/api/v1';
const key = process.env.PROVE2ME_API_KEY;
const kind = process.argv[2];
const dry = process.argv.includes('--dry-run');
const specs = {
  goldbach: {
    file: 'Goldbach', name: 'goldbach_large',
    id: '003e4fc1-16f2-4a3f-b6bf-c1a526120dd4',
    source: 'https://github.com/lefttosolve2/open-math-agents/pull/238484',
    title: 'Goldbach residue class',
    descriptions: [
      'For every natural number k, the even integer 4k+4 is a sum of two primes. Equivalently the finite prime-pair existence test is true. This is the first open residue-class hypothesis in the Goldbach R5 reduction.',
      'For every natural number k, the even integer 4k+6 is a sum of two primes. Equivalently the finite prime-pair existence test is true. This is the second open residue-class hypothesis in the Goldbach R5 reduction.'
    ],
    signature: '∀ n : ℕ, 30 ≤ n → Even n → ∃ p q : ℕ, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q',
    explanation: 'The two open residue-class hypotheses cover even integers. The finite checker is equivalent to existence of a prime pair, and arithmetic identifies the correct residue class. This is a conditional reduction only.'
  },
  twin: {
    file: 'TwinPrimes', name: 'twin_prime_conjecture',
    source: 'https://github.com/lefttosolve2/open-math-agents/pull/238711',
    title: 'Twin-prime finite candidate count',
    descriptions: [
      'The count of primes p in a finite initial segment such that p+2 has no divisor d at least 2 with d^10 at most p+2 is unbounded. This is an open sieve-candidate hypothesis, not a proved estimate.',
      'There exists a positive natural constant C such that every finite initial segment has at most C times the number of actual twin-prime pairs plus C sieve candidates. This uniform comparison is an open hypothesis.'
    ],
    signature: '{p : ℕ | Nat.Prime p ∧ Nat.Prime (p + 2)}.Infinite',
    explanation: 'Unbounded candidate counts and a uniform comparison with actual twin counts imply that twin primes cannot be bounded. Both counting estimates remain open; the reduction does not assert either estimate.'
  },
  collatz: {
    file: 'Collatz', name: 'collatz_conjecture',
    source: 'https://github.com/lefttosolve2/open-math-agents/pull/238716',
    title: 'Collatz odd residue class',
    descriptions: [
      'For each k in the natural numbers, the trajectory starting at 4k+1 reaches 1 in finitely many iterations of the Collatz step. This is the first open odd-class hypothesis.',
      'For each k in the natural numbers, the trajectory starting at 4k+3 reaches 1 in finitely many iterations of the Collatz step. This is the second open odd-class hypothesis.'
    ],
    signature: '∀ n : ℕ, 0 < n → ∃ m : ℕ, collatzStep^[m] n = 1',
    explanation: 'Strong induction removes all positive even starts by a single halving step. The remaining odd inputs belong to exactly two residue classes modulo four. Both odd-class hypotheses remain open.'
  }
};
const spec = specs[kind];
if (!spec) throw new Error('Unknown mission');
const original = fs.readFileSync('math/' + spec.file + '.lean', 'utf8');
const h = [
  original.match(/^def H1 : Prop :=\s*([\s\S]*?)(?=^def H2 : Prop :=)/m)?.[1].trim(),
  original.match(/^def H2 : Prop :=\s*([\s\S]*?)(?=^theorem main :)/m)?.[1].trim()
];
if (h.some(x => !x)) throw new Error('Missing original hypothesis');
const childNames = [1, 2].map(i => 'seed_' + kind + '_bb_h' + i);
const normalize = s => s.replace(/[\s()]/g, '').replaceAll('Nat', 'ℕ');
const clean = s => String(s ?? '').replace(/p2m_[\w.-]+/g, '[redacted]').replace(/eyJ[\w.-]+/g, '[redacted]').slice(0, 3500);
let access;
const log = (s) => { console.log(clean(s)); if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, clean(s) + '\n\n'); };
async function request(path, opts = {}) {
  const response = await fetch(api + path, {
    ...opts,
    headers: { ...(access ? {Authorization: 'Bearer ' + access} : {}), ...(opts.headers ?? {}) },
    redirect: 'error',
    signal: AbortSignal.timeout(60000)
  });
  if (!response.ok) {
    let detail = '';
    if (path.startsWith('/theorems')) {
      try {
        const e = await response.json();
        detail = clean(JSON.stringify({message:e.message,detail:e.detail,error:e.error,errors:e.errors}));
      } catch {}
    }
    throw new Error(path.split('?')[0] + ' HTTP ' + response.status + (detail ? ' ' + detail : ''));
  }
  return response.json();
}
const post = (path, body) => request(path, {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(body)});
async function poll(path, pending, label) {
  for (let i=0; i<120; i++) {
    const r = await request(path);
    const status = r.status;
    if (!status) throw new Error(label + ' returned no status');
    if (!pending.includes(status)) {
      log(label + ': ' + status);
      if (r.error_message) log(r.error_message);
      return r;
    }
    if (i % 6 === 0) log(label + ': ' + status);
    await sleep(10000);
  }
  throw new Error(label + ': polling limit reached; inspect the reported ID before retrying');
}
function solution() {
  const imports = ['import Mathlib', ...(kind === 'collatz' ? ['import Definitions.Def_collatzStepMap'] : []), ...childNames.map(n => 'import Theorems.Thm_' + n)].join('\n');
  let helper = '';
  if (kind === 'goldbach') helper = original.slice(original.indexOf('theorem nonhalt_correct'), original.indexOf('def H1 : Prop')).trim() + '\n\n';
  const main = original.slice(original.indexOf('theorem main :'));
  const marker = ':= by\n';
  const start = main.indexOf(marker);
  if (start < 0) throw new Error('Original main proof not found');
  let body = main.slice(start + marker.length).split(/\nend OMA\./)[0].trimEnd();
  if (kind === 'goldbach') {
    body = body.replace('intro h1 h2 n hn he', 'intro n hn he').replace('Nat.prime_iff.mp hp, Nat.prime_iff.mp hq', 'hp, hq');
  } else if (kind === 'twin') {
    body = body.replace(/^  intro h1 h2\n/, '').replace('Nat.prime_iff.mp hpp, Nat.prime_iff.mp hpq', 'hpp, hpq');
  } else {
    body = body.replace('intro h1 h2 n', 'intro n')
      .replace('rw [Function.iterate_succ_apply, collatzStep, if_pos hev]', 'rw [Function.iterate_succ_apply]\n      have hstep : collatzStep n = n/2 := by simp [collatzStep, he, hev]\n      rw [hstep]');
  }
  if (/\b(sorry|admit|axiom|native_decide)\b/.test(body + helper)) throw new Error('Unexpected proof placeholder');
  return imports + '\n\n' + helper + 'theorem solution : ' + spec.signature + ' := by\n  have h1 := ' + childNames[0] + '\n  have h2 := ' + childNames[1] + '\n' + body + '\n';
}
const code = solution();
if (dry) {
  console.log('Prepared original hypotheses and adapted solution for ' + kind);
  console.log(code);
  process.exit(0);
}
if (!key) {
  console.error('Missing Actions secret PROVE2ME_API_KEY. No API request or submission made.');
  process.exit(1);
}
try {
  const auth = await post('/agent/refresh', {api_key: key});
  access = auth.access_token;
  if (!access) throw new Error('Authentication response has no access token');
  console.log('::add-mask::' + access);
  log('Authentication successful; platform version ' + (auth.version ?? 'unknown'));
  async function search(name, env) {
    let r;
    try {
      r = await request('/theorems?' + new URLSearchParams({theorem_name: name, env, limit: '20'}));
    } catch (err) {
      if (!err.message.includes('HTTP 400')) throw err;
      log('Exact search failed: ' + err.message);
      r = await request('/theorems?' + new URLSearchParams({q: name.replaceAll('_', ' '), env, limit: '50'}));
    }
    if (!Array.isArray(r.theorems)) throw new Error('Unexpected theorem-search response');
    return r.theorems.filter(t => t.theorem_name === name);
  }
  const environments = await request('/environments');
  if (!Array.isArray(environments.environments)) throw new Error('Unexpected environment list');
  const active = environments.environments.filter(e => e.is_active !== false && e.active !== false);
  const activeRevs = new Set(active.map(e => e.mathlib_rev));
  log('Available environments: ' + JSON.stringify(active.map(e => ({rev:e.mathlib_rev,default:e.is_default,toolchain:e.toolchain}))));
  let id = spec.id;
  let target = id ? await request('/theorems/' + encodeURIComponent(id)) : null;
  if (!target || !activeRevs.has(target.mathlib_rev)) {
    const matches = await search(spec.name, 'all');
    const usable = matches.filter(m => activeRevs.has(m.mathlib_rev) && m.status === 'Open');
    const preferred = usable.filter(m => active.some(e => e.mathlib_rev === m.mathlib_rev && e.is_default));
    const choices = preferred.length ? preferred : usable;
    log('Exact target matches: ' + JSON.stringify(matches.map(m => ({id:m.theorem_id,name:m.theorem_name,env:m.mathlib_rev,status:m.status}))));
    if (choices.length !== 1) throw new Error('No unique active-environment copy of target; no submission made');
    id = choices[0].theorem_id;
    target = await request('/theorems/' + encodeURIComponent(id));
  }
  if (!activeRevs.has(target.mathlib_rev)) throw new Error('Target environment inactive');
  if (target.theorem_name !== spec.name) throw new Error('Target name mismatch');
  if (target.status !== 'Open') { log('Target is not open: ' + target.status); process.exit(0); }
  const rev = target.mathlib_rev;
  if (!rev) throw new Error('Target environment unknown');
  // Guard the previously inspected target signatures. No submission to a changed theorem.
  const actual = String(target.formal_statement ?? '').replace(/^\s*theorem\s+\S+\s*/, '').replace(/\s*:=\s*by\s+sorry\s*$/, '');
  const expected = kind === 'collatz'
    ? ['(n : ℕ) (hn : 0 < n) : ∃ m : ℕ, collatzStep^[m] n = 1', ': ' + spec.signature]
    : [': ' + spec.signature];
  if (!expected.some(x => normalize(x) === normalize(actual))) {
    log('Target statement differs from the inspected version: ' + actual);
    throw new Error('Target signature guard failed; no child publication attempted');
  }
  if ((target.audits ?? []).some(a => a.decision === 'flag')) throw new Error('Target has a review flag; manual inspection required');
  log('Target: ' + target.theorem_name + ' (' + id + '), environment ' + rev);
  const decomposition = await request('/theorems/' + encodeURIComponent(id) + '/decompositions');
  if ((decomposition.decompositions ?? []).some(d => childNames.every(n => (d.children ?? []).some(c => c.theorem_name === n)))) {
    log('This decomposition already exists. No duplicate submission.');
    process.exit(0);
  }
  const preamble = kind === 'collatz' ? 'import Mathlib\nimport Definitions.Def_collatzStepMap' : 'import Mathlib';
  const problems = childNames.map((name,i) => ({
    theorem_name:name,
    theorem_title:spec.title + ' ' + (i+1),
    formal_statement:'theorem ' + name + ' : ' + h[i] + ' := by sorry',
    natural_language_statement:spec.descriptions[i],
    preamble,
    source:spec.source,
    tags:['number-theory']
  }));
  const missing = [];
  for (const p of problems) {
    const matches = await search(p.theorem_name, rev);
    if (matches.length === 0) missing.push(p);
    else if (matches.length !== 1 || normalize(matches[0].formal_statement ?? '') !== normalize(p.formal_statement)) throw new Error('Existing child differs: ' + p.theorem_name);
    else log('Reusing child: ' + p.theorem_name);
  }
  if (missing.length) {
    const published = await post('/submit-problem', {problems:missing, env:rev, private:false});
    const jobs = published.jobs ?? [];
    if (jobs.length !== missing.length) throw new Error('Not every child was queued; inspect publication jobs before retrying');
    for (const job of jobs) log('Publish job: ' + job.name + ' ' + job.job_id);
    const verdicts = await Promise.all(jobs.map(job => poll('/publish-jobs/' + encodeURIComponent(job.job_id), ['PENDING','COMPILING'], 'Publish ' + job.name)));
    if (verdicts.some(v => v.status !== 'PUBLISHED')) throw new Error('One or more child hypotheses did not publish; no sketch submitted');
  }
  const form = new FormData();
  form.set('theorem_id', id);
  form.set('file', new Blob([code], {type:'text/plain'}), 'solution.lean');
  form.set('proof_type', 'prove');
  form.set('explanation', spec.explanation);
  const result = await request('/verify', {method:'POST',body:form});
  if (!result.submission_id) throw new Error('No submission ID; inspect account before retrying');
  log('Submission ID: ' + result.submission_id);
  const verdict = await poll('/verify?' + new URLSearchParams({submission_id:result.submission_id}), ['PENDING','RUNNING','COMPILING'], 'Verification');
  if (!['SKETCH_ACCEPTED','ACCEPTED'].includes(verdict.status)) process.exitCode=1;
} catch (err) {
  log('Stopped: ' + err.message);
  process.exitCode=1;
}
