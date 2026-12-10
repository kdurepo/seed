"""Finite diagnostics for the eight merged BB reductions. NOT a proof of a universal hypothesis."""
from bisect import bisect_left
from math import isqrt, ceil
import json

def run():
    N = 1_000_000
    prime = bytearray(b"\x01") * (N + 3)
    prime[:2] = b"\x00\x00"
    for d in range(2, isqrt(N+2)+1):
        if prime[d]:
            prime[d*d:N+3:d] = b"\x00" * ((N+2-d*d)//d+1)
    primes = [p for p in range(2,N+3) if prime[p]]
    out = {}
    for i,r in enumerate((4,6),1):
        values = range(r,100_001,4)
        failures = [n for n in values if not any(prime[n-p] for p in primes if p<=n//2)]
        out[f"Goldbach.H{i}"] = {"tested":len(values),"upper_n":100000,"counterexamples":failures}
    for i,r in enumerate((1,2),1):
        values=range(r,1000,2)
        failures=[n for n in values if primes[bisect_left(primes,n*n+1)] >= (n+1)**2]
        out[f"Legendre.H{i}"]={"tested":len(values),"upper_n":999,"counterexamples":failures}
    # For this finite range, d^10 <= p+2 implies d <= 3.
    assert 4**10 > N+2
    candidates=twins=0
    max_ratio_num,max_ratio_den=0,1
    max_at=0
    for p in primes:
        if p>=N:
            break
        if all((p+2)%d != 0 for d in (2,3) if d**10<=p+2):
            candidates+=1
        if prime[p+2]:
            twins+=1
        if candidates*max_ratio_den>max_ratio_num*(twins+1):
            max_ratio_num,max_ratio_den=candidates,twins+1
            max_at=p+1
    out["Twin.H1"]={"X":N,"candidate_count":candidates}
    out["Twin.H2"]={"all_prefixes_X_le":N,"twin_count_at_X":twins,
        "finite_C":max(1,(max_ratio_num+max_ratio_den-1)//max_ratio_den),
        "maximum_ratio":max_ratio_num/max_ratio_den,"at_X":max_at}
    # Cache only paths whose convergence has been checked; bound the search.
    cache={1:0}
    counts={1:0,3:0}
    maximum={1:0,3:0}
    unresolved={1:[],3:[]}
    for n in range(1,100001,2):
        r=n%4
        x=n
        path=[]
        seen=set()
        while x not in cache and x not in seen and len(path)<100000:
            path.append(x)
            seen.add(x)
            x=x//2 if x%2==0 else 3*x+1
        counts[r]+=1
        if x not in cache:
            unresolved[r].append(n)
            continue
        t=cache[x]
        for y in reversed(path):
            t+=1
            cache[y]=t
        maximum[r]=max(maximum[r],cache[n])
    for i,r in enumerate((1,3),1):
        out[f"Collatz.H{i}"]={"tested":counts[r],"upper_n":100000,
            "unresolved":unresolved[r],"max_steps_to_one":maximum[r]}
    return out

if __name__=="__main__":
    print(json.dumps({"scope":"finite diagnostics only; no unbounded proof", "results":run()},indent=2))
