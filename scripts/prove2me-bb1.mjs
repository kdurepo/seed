import fs from 'node:fs';
import {setTimeout as sleep} from 'node:timers/promises';

const API='https://prove2.me/api/v1';
const ENV='0df444a360eaa60ab8c11dca51a86af692955474';
const SOURCE='https://github.com/kdurepo/seed/blob/291e112ef32cf95f7c91ed8dbd777ab54d24b385/research/BB1Progress.lean';
const DEF='seed_bb1_progress_core';
const input=fs.readFileSync('research/BB1Progress.lean','utf8');
const lean=input.replace(/\/-[\s\S]*?-\//g,'')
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
const definition='import Mathlib\n\n'+blocks.filter(b=>/^(namespace |end |structure |def )/.test(b)).join('\n\n')+'\n';
const jobs=[
  {name:'SeedBB1.busy_beaver_one',id:'seed_bb1_max_halting_time',title:'One-state two-symbol blank-tape busy beaver bound',args:'',deps:[...declarations.keys()].filter(n=>n.startsWith('SeedBB1.')),desc:'For one-state two-symbol Turing machines on an initially blank tape, the maximum first-halting time is exactly one transition, under the specified machine model. The theorem establishes both attainment and an upper bound.'},
  {name:'SeedBB1Progress.four_one_descent',id:'seed_bb1_collatz_four_one_descent',title:'Three-step Collatz descent for 4k+1',args:'k hk',deps:['SeedBB1Progress.four_one','SeedBB1Progress.four_one_descent'],desc:'For every positive natural number k, three applications of the standard Collatz map to 4k+1 yield 3k+1, strictly smaller than 4k+1.'},
  {name:'SeedBB1Progress.collatz_from_three_mod_four',id:'seed_bb1_collatz_three_mod_four_bridge',title:'Collatz reduction to the odd class 4k+3',args:'h3',deps:['SeedBB1Progress.four_one','SeedBB1Progress.collatz_from_three_mod_four'],desc:'If every natural number of the form 4k+3 reaches 1 under the standard Collatz iteration, every positive natural number reaches 1. This is a conditional implication, not a proof of the convergence hypothesis.'},
  {name:'SeedBB1Progress.goldbach_even_through_102',id:'seed_bb1_goldbach_even_through_102',title:'Finite Goldbach checker through 102',args:'n hn hmax he',deps:['SeedGoldbachBB.pair_correct','SeedBB1Progress.goldbach_4_bounded','SeedBB1Progress.goldbach_6_bounded','SeedBB1Progress.goldbach_even_through_102'],desc:'For every even natural number between 4 and 102 inclusive, the finite prime-pair existence checker returns true. This theorem covers only the specified finite range.'},
  {name:'SeedBB1Progress.legendre_bounded',id:'seed_bb1_legendre_through_25',title:'Finite Legendre checker through index 25',args:'n hn hmax',deps:['SeedBB1Progress.legendre_bounded'],desc:'For every natural number n from 1 through 25, the finite checker finds a prime strictly between n squared and (n+1) squared. No unbounded assertion is made.'},
  {name:'SeedBB1Progress.twin_h1_bounded',id:'seed_bb1_twin_candidate_count_bounded',title:'Finite sieve-candidate count for twin primes',args:'K hk',deps:['SeedBB1Progress.twin_h1_bounded'],desc:'For each natural K at most five, there exists a finite initial segment containing at least K prime candidates p for which p+2 has no divisor d at least two with d to the tenth power at most p+2. This does not assert unboundedness.'},
  {name:'SeedBB1Progress.twin_h2_bounded',id:'seed_bb1_twin_comparison_bounded',title:'Bounded-range comparison of sieve and twin counts',args:'B',deps:['SeedBB1Progress.twin_h2_bounded'],desc:'For every finite bound B there is a positive natural constant C such that for every X at most B the sieve candidate count is bounded by C times the actual twin-prime count plus C. The constant may depend on B; no uniform bound over all X is asserted.'}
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
  fs.writeFileSync('prove2me-generated/SeedBB1Core.lean',definition);
  for(const j of jobs) {
    fs.writeFileSync('prove2me-generated/'+j.id+'.lean',j.solution.replace('import Definitions.Def_'+DEF,definition.replace(/^import Mathlib\n/,'').trim()));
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
    const published=await post('/submit-definition',{definition_name:DEF,definition_title:'BB(1) finite-checker definitions',definition,natural_language_statement:'Machine commands, configurations, blank-tape runs, finite prime-pair and prime-interval checkers, and finite sieve counts. This module defines the objects used in the verified Seed BB(1) lemmas; it contains no open assertions.',source:SOURCE,env:ENV,tags:['number-theory']});
    if(!published.job_id) throw Error('No definition job ID');
    log('Definition publish job: '+published.job_id);
    const v=await poll('/publish-jobs/'+published.job_id,['PENDING','COMPILING'],'Definition');
    if(v.status!=='PUBLISHED') throw Error('Definition publication failed');
  }else{
    const d=await req('/definitions/'+definitions[0].definition_id);
    if(norm(d.definition)!==norm(definition)) throw Error('Existing definition differs from verified source');
    log('Reusing definition '+DEF);
  }
  const recovery={
    seed_bb1_max_halting_time:'ec218ab8-d092-4647-b9bf-4258d3bad8fa',
    seed_bb1_collatz_four_one_descent:'748ec369-ccf4-46da-b776-667f4556cca5',
    seed_bb1_collatz_three_mod_four_bridge:'36d492b9-3c92-417f-a621-fb43d32f7170',
    seed_bb1_goldbach_even_through_102:'aff0f3b9-f3dc-4b78-97ba-946ce63f7831',
    seed_bb1_legendre_through_25:'f8a53c63-7152-4a27-a642-7d347b20f80d',
    seed_bb1_twin_candidate_count_bounded:'85056ed1-da42-4845-b995-8ca5e1ad2df1',
    seed_bb1_twin_comparison_bounded:'41025479-0ca9-48a2-af7e-67b211c6cc82'
  };
  const missing=[];
  for(const j of jobs){
    const matches=await find('theorems',j.id);
    if(matches.length===0){
      const v=await poll('/publish-jobs/'+recovery[j.id],['PENDING','COMPILING'],'Recover '+j.id);
      if(v.status==='PUBLISHED'&&v.theorem_id) j.theoremId=v.theorem_id;
      else {log('Prior publication not successful: '+j.id+'; inspect before republishing');process.exitCode=1;}
    }
    else if(matches.length===1 && norm(matches[0].formal_statement)===norm(j.problem.formal_statement)) j.theoremId=matches[0].theorem_id;
    else throw Error('Existing theorem ambiguous or changed: '+j.id);
  }
  if(missing.length){
    const p=await post('/submit-problem',{problems:missing.map(j=>j.problem),env:ENV,private:false});
    for(const j of p.jobs??[]) log('Publish job: '+j.name+' '+j.job_id);
    if(p.jobs?.length!==missing.length) throw Error('Some problem publications did not queue');
    const results=await Promise.all(p.jobs.map(async job=>{
      const v=await poll('/publish-jobs/'+job.job_id,['PENDING','COMPILING'],'Publish '+job.name);
      return {name:job.name,v};
    }));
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
