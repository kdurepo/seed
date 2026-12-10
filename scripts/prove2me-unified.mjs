import fs from 'node:fs';
import {setTimeout as sleep} from 'node:timers/promises';

const API='https://prove2.me/api/v1';
const ENV='0df444a360eaa60ab8c11dca51a86af692955474';
const SOURCE='https://github.com/kdurepo/seed/blob/b7c30fd8fd7948f01b27d2e29fb3ad03964191c6/research/BB1Unified.lean';
const DEF='seed_bb1_unified_core';
const CORE='seed_bb1_encoding_core';
const input=fs.readFileSync('research/BB1Unified.lean','utf8');
const lean=input.replace(/\/-[\s\S]*?-\//g,'')
  .replace(/^\s*--.*$/gm,'')
  .replace(/\bBB1Unified\b/g,'SeedBB1Unified')
  .replace(/\bBB1SAT\b/g,'SeedBB1SAT')
  .replace(/\bBB1Encoding\b/g,'SeedBB1Encoding')
  .replace(/\bBB1Progress\b/g,'SeedBB1Progress')
  .replace(/\bGoldbachBB\b/g,'SeedGoldbachBB')
  .replace(/\bBB1\b/g,'SeedBB1');
const blocks=lean.split(/(?=^(?:namespace |end |structure |inductive |abbrev |def |theorem |#print ))/m).map(s=>s.trim()).filter(Boolean);
let ns='';
const declarations=new Map();
for(const block of blocks){
  if(block.startsWith('namespace ')) ns=block.slice(10).trim();
  else if(block.startsWith('end ')) ns='';
  else if(block.startsWith('theorem ')){
    const match=block.match(/^theorem\s+(\w+)([\s\S]*?)\s*:=\s*([\s\S]*)$/);
    if(!match) throw Error('Cannot parse theorem: '+block.slice(0,80));
    declarations.set(ns+'.'+match[1],{namespace:ns,name:match[1],signature:match[2],block,body:match[3]});
  }
}
const allDefinitions='import Mathlib\n\n'+blocks.filter(b=>/^(namespace |end |structure |inductive |abbrev |def )/.test(b)).join('\n\n')+'\n';
const start=allDefinitions.indexOf('namespace SeedBB1SAT');
if(start<0) throw Error('Unified definitions not found');
const definition='import Mathlib\nimport Definitions.Def_'+CORE+'\n\n'+allDefinitions.slice(start);
const jobs=[
  {
    "name": "SeedBB1SAT.key_correct",
    "id": "seed_bb1_sat_key_correct",
    "args": "n F",
    "title": "Exact recursive finite Boolean satisfiability key",
    "desc": "For every Boolean predicate F over n Boolean variables, the recursively computed key equals true exactly when some assignment satisfies F. The procedure enumerates branches and no polynomial-time claim is made.",
    "deps": [
      "SeedBB1SAT.key_correct"
    ]
  },
  {
    "name": "SeedBB1Unified.machine_correct",
    "id": "seed_bb1_unified_machine_correct",
    "args": "q",
    "title": "Unified BB(1) encoding for SAT and arithmetic predicates",
    "desc": "For each query in the finite query datatype (SAT, Goldbach, Legendre, twin primes, sieve candidates, or bounded Collatz iteration), the encoded one-state machine halts exactly when the original finite predicate holds. This proves the common encoding, not the corresponding unbounded conjectures.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.nonstops_iff",
      "SeedGoldbachBB.pair_correct",
      "SeedBB1Encoding.legendre_point",
      "SeedBB1SAT.key_correct",
      "SeedBB1Unified.key_correct",
      "SeedBB1Unified.machine_correct"
    ]
  },
  {
    "name": "SeedBB1Unified.cnf_iff",
    "id": "seed_bb1_unified_cnf_iff",
    "args": "F",
    "title": "Exact BB(1) encoding of finite CNF satisfiability",
    "desc": "For each finite CNF formula, the common encoded machine halts if and only if some Boolean assignment satisfies the CNF. Constructing the key may take exponential time; P=NP is not claimed.",
    "deps": [
      "SeedBB1.initial_ahead",
      "SeedBB1.step_ahead",
      "SeedBB1.run_ahead",
      "SeedBB1.accepts_correct",
      "SeedBB1.encode_correct",
      "SeedBB1Encoding.stops_iff",
      "SeedBB1Encoding.nonstops_iff",
      "SeedGoldbachBB.pair_correct",
      "SeedBB1Encoding.legendre_point",
      "SeedBB1SAT.key_correct",
      "SeedBB1Unified.key_correct",
      "SeedBB1Unified.machine_correct",
      "SeedBB1Unified.sat_iff",
      "SeedBB1Unified.cnf_iff"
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
    const published=await post('/submit-definition',{definition_name:DEF,definition_title:'BB(1) unified SAT and arithmetic query definitions',definition,natural_language_statement:'Unified query datatype, recursive Boolean SAT key, shared machine and counter-machine encodings, CNF syntax and evaluation. No open assertion is included.',source:SOURCE,env:ENV,tags:['number-theory']});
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
