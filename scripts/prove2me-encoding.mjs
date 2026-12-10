import fs from 'node:fs';
import {setTimeout as sleep} from 'node:timers/promises';

const API='https://prove2.me/api/v1';
const ENV='0df444a360eaa60ab8c11dca51a86af692955474';
const SOURCE='https://github.com/kdurepo/seed/blob/f714ec934284e4f8bdacb45939c8250b6bf4038d/research/BB1Encoding.lean';
const DEF='seed_bb1_encoding_core';
const CORE='seed_bb1_progress_core';
const input=fs.readFileSync('research/BB1Encoding.lean','utf8');
const lean=input.replace(/\/-[\s\S]*?-\//g,'')
  .replace(/\bBB1Encoding\b/g,'SeedBB1Encoding')
  .replace(/\bBB1Progress\b/g,'SeedBB1Progress')
  .replace(/\bGoldbachBB\b/g,'SeedGoldbachBB')
  .replace(/\bBB1\b/g,'SeedBB1');
const blocks=lean.split(/(?=^(?:namespace |end |structure |def |theorem |#print ))/m).map(s=>s.trim()).filter(Boolean);
let ns='';
const declarations=new Map();
for(const block of blocks){
  if(block.startsWith('namespace ')) ns=block.slice(10).trim();
  else if(block.startsWith('end ')) ns='';
  else if(block.startsWith('theorem ')){
    const match=block.match(/^theorem\s+(\w+)([\s\S]*?) := ([\s\S]*)$/);
    if(!match) throw Error('Cannot parse theorem: '+block.slice(0,80));
    declarations.set(ns+'.'+match[1],{namespace:ns,name:match[1],signature:match[2],block,body:match[3]});
  }
}
const allDefinitions='import Mathlib\n\n'+blocks.filter(b=>/^(namespace |end |structure |def )/.test(b)).join('\n\n')+'\n';
const start=allDefinitions.indexOf('namespace SeedBB1Encoding');
if(start<0) throw Error('Encoding definitions not found');
const definition='import Mathlib\nimport Definitions.Def_'+CORE+'\n\n'+allDefinitions.slice(start);
const jobs=[
  {
    "name": "SeedBB1Encoding.first_stop_iff",
    "id": "seed_bb1_encoding_first_stop_iff",
    "args": "b t",
    "title": "Exact first-halting time of an encoded Boolean",
    "desc": "For every Boolean b and time t, the encoded one-state machine first stops at t exactly when t is one and b is true.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1.first_halt_iff",
      "SeedBB1Encoding.first_stop_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.gold_h1_iff",
    "id": "seed_bb1_encoding_gold_h1_iff",
    "args": "",
    "title": "Goldbach first residue class and BB(1) nonhalting",
    "desc": "The original residue-class hypothesis for integers 4k+4 is equivalent to nonhalting of the corresponding encoded machine for every k. This is an equivalence, not a proof of either side.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.nonstops_iff",
      "SeedBB1Encoding.neg_eq_false_iff",
      "SeedBB1Encoding.gold_h1_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.gold_h2_iff",
    "id": "seed_bb1_encoding_gold_h2_iff",
    "args": "",
    "title": "Goldbach second residue class and BB(1) nonhalting",
    "desc": "The original residue-class hypothesis for integers 4k+6 is equivalent to nonhalting of the corresponding encoded machine for every k. This is an equivalence, not a proof of either side.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.nonstops_iff",
      "SeedBB1Encoding.neg_eq_false_iff",
      "SeedBB1Encoding.gold_h2_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.gold_bounded_nonhalt",
    "id": "seed_bb1_encoding_gold_bounded_nonhalt",
    "args": "n hn hb he",
    "title": "Bounded Goldbach nonhalting certificate",
    "desc": "For each even natural number from 4 to 102, the encoded counterexample machine never halts.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedGoldbachBB.pair_correct",
      "SeedBB1Progress.goldbach_4_bounded",
      "SeedBB1Progress.goldbach_6_bounded",
      "SeedBB1Progress.goldbach_even_through_102",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.nonstops_iff",
      "SeedBB1Encoding.gold_bounded_nonhalt"
    ]
  },
  {
    "name": "SeedBB1Encoding.legendre_all_iff",
    "id": "seed_bb1_encoding_legendre_all_iff",
    "args": "",
    "title": "Legendre conjecture and BB(1) nonhalting",
    "desc": "The assertion of a prime between every consecutive pair of positive squares is equivalent to universal nonhalting of the encoded finite counterexample tests. The equivalence does not establish the conjecture.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.nonstops_iff",
      "SeedBB1Encoding.legendre_point",
      "SeedBB1Encoding.legendre_all_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.legendre_bounded_nonhalt",
    "id": "seed_bb1_encoding_legendre_bounded_nonhalt",
    "args": "n hn hb",
    "title": "Bounded Legendre nonhalting certificate",
    "desc": "For indices 1 through 25, the encoded prime-interval counterexample machines never halt.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Progress.legendre_bounded",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.nonstops_iff",
      "SeedBB1Encoding.legendre_bounded_nonhalt"
    ]
  },
  {
    "name": "SeedBB1Encoding.twin_h1_iff",
    "id": "seed_bb1_encoding_twin_h1_iff",
    "args": "",
    "title": "Twin-prime sieve candidate count and machine count",
    "desc": "Unboundedness of the original finite candidate count is equivalent to unboundedness of the number of encoded machines that halt at one transition. Neither unbounded assertion is established.",
    "deps": [
      "SeedBB1Encoding.candidateCount_eq",
      "SeedBB1Encoding.twin_h1_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.twin_h2_iff",
    "id": "seed_bb1_encoding_twin_h2_iff",
    "args": "",
    "title": "Twin-prime uniform comparison and machine count",
    "desc": "The original uniform comparison between sieve candidates and twin primes is equivalent to the corresponding comparison of encoded first-step halting counts. The uniform comparison remains open.",
    "deps": [
      "SeedBB1Encoding.candidateCount_eq",
      "SeedBB1Encoding.twinCount_eq",
      "SeedBB1Encoding.twin_h2_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.twin_all_iff",
    "id": "seed_bb1_encoding_twin_all_iff",
    "args": "",
    "title": "Twin-prime infinitude and encoded machine halting",
    "desc": "Infinitude of the indices whose encoded twin-prime machines halt is equivalent to infinitude of the twin primes. This establishes only the equivalence.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.twin_point",
      "SeedBB1Encoding.twin_all_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.collatz_all_iff",
    "id": "seed_bb1_encoding_collatz_all_iff",
    "args": "",
    "title": "Collatz convergence and encoded bounded runs",
    "desc": "For each positive input, existence of a finite iteration count whose encoded machine halts is equivalent to convergence to one. This establishes only the equivalence.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.collatz_point",
      "SeedBB1Encoding.collatz_all_iff"
    ]
  },
  {
    "name": "SeedBB1Encoding.collatz_from_encoded_three_mod_four",
    "id": "seed_bb1_encoding_collatz_from_encoded_three_mod_four",
    "args": "h",
    "title": "Collatz reduction using encoded runs of the 4k+3 class",
    "desc": "If every input 4k+3 has a finite iteration count for which the encoded machine halts, then every positive input does. The 4k+3 hypothesis is not proved.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Progress.four_one",
      "SeedBB1Progress.collatz_from_three_mod_four",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.collatz_point",
      "SeedBB1Encoding.collatz_all_iff",
      "SeedBB1Encoding.collatz_from_encoded_three_mod_four"
    ]
  }
];
for(const job of jobs){
  const target=declarations.get(job.name);
  if(!target) throw Error('Missing target '+job.name);
  const preamble='import Mathlib\nimport Definitions.Def_'+DEF+'\nopen '+target.namespace;
  job.problem={theorem_name:job.id,theorem_title:job.title,
    formal_statement:'theorem '+job.id+target.signature+' := by sorry',
    natural_language_statement:job.desc,preamble,source:SOURCE,tags:['number-theory']};
  const deps=job.deps.map(name=>{
    const d=declarations.get(name);
    if(!d) throw Error('Missing dependency '+name);
    return 'namespace '+d.namespace+'\n\n'+d.block+'\n\nend '+d.namespace;
  }).join('\n\n');
  job.solution='import Mathlib\nimport Definitions.Def_'+DEF+'\n\n'+deps+
    '\n\nopen '+target.namespace+'\n\ntheorem solution'+target.signature+' := by\n  exact '+job.name+(job.args?' '+job.args:'')+'\n';
  if(/\b(sorry|admit|axiom|native_decide)\b/.test(job.solution)) throw Error('Incomplete solution '+job.id);
}
if(process.argv.includes('--dry-run')){
  fs.mkdirSync('prove2me-generated',{recursive:true});
  fs.writeFileSync('prove2me-generated/SeedBB1Core.lean',allDefinitions);
  for(const j of jobs) {
    fs.writeFileSync('prove2me-generated/'+j.id+'.lean',j.solution.replace('import Definitions.Def_'+DEF,allDefinitions.replace(/^import Mathlib\n/,'').trim()));
  }
  console.log('Prepared '+jobs.length+' exact source-backed proof files.');
  process.exit(0);
}
const key=process.env.PROVE2ME_API_KEY;
if(!key) throw Error('Missing Actions secret PROVE2ME_API_KEY');
let token;
const clean=s=>String(s??'').replace(/p2m_[\w.-]+/g,'[redacted]').replace(/eyJ[\w.-]+/g,'[redacted]').slice(0,3000);
function log(s){console.log(clean(s));if(process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY,clean(s)+'\n\n');}
async function req(path,opts={}){
  const safe=(opts.method??'GET')==='GET';
  for(let attempt=0;attempt<6;attempt++){
    try{
      const r=await fetch(API+path,{...opts,headers:{...(token?{Authorization:'Bearer '+token}:{}),...opts.headers},redirect:'error',signal:AbortSignal.timeout(60000)});
      if(!r.ok){
        const err=Error(path.split('?')[0]+' HTTP '+r.status);
        err.status=r.status;
        throw err;
      }
      return await r.json();
    }catch(err){
      if(!safe||attempt===5||(err.status&&err.status!==429&&err.status<500)) throw err;
      log('Retry read '+path.split('?')[0]+' ('+(attempt+1)+'): '+err.message);
      await sleep(1500*2**attempt);
    }
  }
}
const post=(path,body)=>req(path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
async function poll(path,pending,label){
  for(let i=0;i<100;i++){
    const r=await req(path);
    if(!r.status) throw Error('Missing status: '+label);
    if(!pending.includes(r.status)){
      log(label+': '+r.status);
      if(r.error_message) log(r.error_message);
      return r;
    }
    if(i%6===0) log(label+': '+r.status);
    await sleep(10000);
  }
  throw Error('Polling limit: '+label);
}
async function find(type,name){
  const field=type==='theorems'?'theorem_name':'definition_name';
  const r=await req('/'+type+'?'+new URLSearchParams({[field]:name,env:ENV,limit:'20'}));
  if(!Array.isArray(r[type])) throw Error('Unexpected '+type+' response');
  return r[type].filter(x=>x[field]===name);
}
const norm=s=>String(s??'').replace(/\s+/g,'').replaceAll('ℕ','Nat');
async function main(){
  const a=await post('/agent/refresh',{api_key:key});
  token=a.access_token;
  if(!token) throw Error('No access token');
  console.log('::add-mask::'+token);
  log('Prove2Me authenticated: '+a.version);
  const e=await req('/environments');
  if(!e.environments?.some(x=>x.mathlib_rev===ENV&&x.active!==false&&x.is_active!==false)) throw Error('Previously verified Mathlib environment not active');
  const definitions=await find('definitions',DEF);
  if(definitions.length>1) throw Error('Ambiguous definition');
  if(definitions.length===0){
    const published=await post('/submit-definition',{definition_name:DEF,definition_title:'BB(1) conjecture encoding definitions',definition,natural_language_statement:'Machine encodings for finite prime-pair tests, prime-interval tests, twin-prime candidate counts, and bounded Collatz runs. No open assertions are included.',source:SOURCE,env:ENV,tags:['number-theory']});
    if(!published.job_id) throw Error('No definition job ID');
    log('Definition publish job: '+published.job_id);
    const v=await poll('/publish-jobs/'+published.job_id,['PENDING','COMPILING'],'Definition');
    if(v.status!=='PUBLISHED') throw Error('Definition publication failed');
  }else{
    const d=await req('/definitions/'+definitions[0].definition_id);
    if(norm(d.definition)!==norm(definition)) throw Error('Existing definition differs from verified source');
    log('Reusing definition '+DEF);
  }
  const missing=[];
  for(const j of jobs){
    const matches=await find('theorems',j.id);
    if(matches.length===0) missing.push(j);
    else if(matches.length===1 && norm(matches[0].formal_statement)===norm(j.problem.formal_statement)) j.theoremId=matches[0].theorem_id;
    else throw Error('Existing theorem ambiguous or changed: '+j.id);
  }
  if(missing.length){
    const p=await post('/submit-problem',{problems:missing.map(j=>j.problem),env:ENV,private:false});
    for(const j of p.jobs??[]) log('Publish job: '+j.name+' '+j.job_id);
    if(p.jobs?.length!==missing.length) throw Error('Some problem publications did not queue');
    const results=[];
    for(const job of p.jobs){
      const v=await poll('/publish-jobs/'+job.job_id,['PENDING','COMPILING'],'Publish '+job.name);
      results.push({name:job.name,v});
    }
    for(const {name,v} of results){
      if(v.status==='PUBLISHED'&&v.theorem_id) jobs.find(j=>j.id===name).theoremId=v.theorem_id;
      else {log('Publication not successful: '+name);process.exitCode=1;}
    }
  }
  for(const j of jobs){
    if(!j.theoremId) continue;
    try{
      const t=await req('/theorems/'+j.theoremId);
      if(t.theorem_name!==j.id||norm(t.formal_statement)!==norm(j.problem.formal_statement)) throw Error('Target signature changed');
      if(t.status==='Proved'){log(j.id+': already Proved');continue;}
      if(t.status!=='Open') throw Error('Target not Open');
      const past=await req('/theorems/'+j.theoremId+'/submissions');
      if(past.submissions?.some(x=>x.status==='ACCEPTED')){log(j.id+': existing accepted proof');continue;}
      const pending=past.submissions?.find(x=>['PENDING','COMPILING','RUNNING'].includes(x.status));
      if(pending){
        const pendingId=pending.submission_id??pending.id;
        if(!pendingId)throw Error('Existing pending submission has no ID');
        const v=await poll('/verify?'+new URLSearchParams({submission_id:pendingId}),['PENDING','COMPILING','RUNNING'],j.id);
        if(v.status!=='ACCEPTED')process.exitCode=1;
        continue;
      }
      const form=new FormData();
      form.set('theorem_id',j.theoremId);
      form.set('file',new Blob([j.solution],{type:'text/plain'}),'solution.lean');
      form.set('proof_type','prove');
      form.set('explanation',j.desc+' The complete proof is extracted from the verified Seed source: '+SOURCE+'.');
      const p=await req('/verify',{method:'POST',body:form});
      if(!p.submission_id) throw Error('No submission ID');
      log(j.id+' Submission ID: '+p.submission_id+' theorem '+j.theoremId);
      const verdict=await poll('/verify?'+new URLSearchParams({submission_id:p.submission_id}),['PENDING','COMPILING','RUNNING'],j.id);
      if(verdict.status!=='ACCEPTED') process.exitCode=1;
    }catch(err){log(j.id+' Stopped: '+err.message);process.exitCode=1;}
  }
}
main().catch(err=>{log('Stopped: '+err.message);process.exitCode=1;});
