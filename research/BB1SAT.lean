import Mathlib

namespace BB1

structure Command where
  write : Bool
  right : Bool
  stop : Bool
  deriving DecidableEq, Repr

structure Machine where
  onZero : Command
  onOne : Command
  deriving DecidableEq, Repr

structure Config where
  head : Int
  tape : Int → Bool
  halted : Bool

def initial : Config := ⟨0, fun _ => false, false⟩

def step (M : Machine) (c : Config) : Config :=
  if c.halted then c else
    let a := if c.tape c.head then M.onOne else M.onZero
    ⟨c.head + (if a.right then 1 else -1),
      fun i => if i = c.head then a.write else c.tape i, a.stop⟩

def run (M : Machine) : Nat → Config
  | 0 => initial
  | k+1 => step M (run M k)

def ahead (M : Machine) (c : Config) : Prop :=
  c.halted = false ∧
  ∀ i : Int, (if M.onZero.right then c.head ≤ i else i ≤ c.head) →
    c.tape i = false

theorem initial_ahead (M : Machine) : ahead M initial := by
  exact ⟨rfl, fun _ _ => rfl⟩

theorem step_ahead (M : Machine) (h : M.onZero.stop = false)
    (c : Config) (hc : ahead M c) : ahead M (step M c) := by
  rcases hc with ⟨hh, hb⟩
  have hz : c.tape c.head = false := by
    apply hb
    split <;> omega
  simp only [step, hh, Bool.false_eq_true, if_false, hz]
  refine ⟨h, ?_⟩
  intro i hi
  by_cases hd : M.onZero.right = true
  · simp [hd] at hi
    have hne : i ≠ c.head := by omega
    simp only [hne, if_false]
    apply hb
    simp [hd]
    omega
  · have hf : M.onZero.right = false := by
      cases he : M.onZero.right <;> simp_all
    simp [hf] at hi
    have hne : i ≠ c.head := by omega
    simp only [hne, if_false]
    apply hb
    simp [hf]
    omega

theorem run_ahead (M : Machine) (h : M.onZero.stop = false)
    (k : Nat) : ahead M (run M k) := by
  induction k with
  | zero => exact initial_ahead M
  | succ k ih => exact step_ahead M h _ ih

def accepts (M : Machine) : Bool := M.onZero.stop

theorem accepts_correct (M : Machine) :
    accepts M = true ↔ ∃ k : Nat, (run M k).halted = true := by
  constructor
  · intro h
    exact ⟨1, by simpa [run, step, initial, accepts] using h⟩
  · rintro ⟨k, hk⟩
    cases h : M.onZero.stop with
    | false =>
      have hh := (run_ahead M h k).1
      rw [hh] at hk
      contradiction
    | true => exact h

def encode (b : Bool) : Machine :=
  ⟨⟨true, true, b⟩, ⟨true, true, false⟩⟩

theorem encode_correct (b : Bool) : accepts (encode b) = b := rfl

/-- First entry into the halting state, measured in transitions. -/
def FirstHaltsAt (M : Machine) (k : Nat) : Prop :=
  (run M k).halted = true ∧
    ∀ j : Nat, j < k → (run M j).halted = false

/-- Every halting one-state, two-symbol blank-tape machine stops at step 1. -/
theorem first_halt_iff (M : Machine) (k : Nat) :
    FirstHaltsAt M k ↔ k = 1 ∧ accepts M = true := by
  constructor
  · rintro ⟨hh, hb⟩
    have ha := (accepts_correct M).mpr ⟨k, hh⟩
    have h1 : (run M 1).halted = true := by
      simpa [run, step, initial, accepts] using ha
    have hk0 : k ≠ 0 := by
      intro hz
      subst k
      simp [run, initial] at hh
    have hle : k ≤ 1 := by
      by_contra hn
      have hf := hb 1 (by omega)
      simp [h1] at hf
    exact ⟨by omega, ha⟩
  · rintro ⟨rfl, ha⟩
    refine ⟨?_, ?_⟩
    · simpa [run, step, initial, accepts] using ha
    · intro j hj
      have hj0 : j = 0 := by omega
      subst j
      rfl

/-- The maximum first-halting time is exactly 1: both attainment and upper bound. -/
theorem busy_beaver_one :
    (∃ M : Machine, FirstHaltsAt M 1) ∧
    ∀ (M : Machine) (k : Nat), FirstHaltsAt M k → k ≤ 1 := by
  constructor
  · exact ⟨encode true, (first_halt_iff (encode true) 1).mpr ⟨rfl, rfl⟩⟩
  · intro M k h
    exact le_of_eq ((first_halt_iff M k).mp h).1

end BB1

namespace BB1SAT

-- A Boolean predicate on n bits; CNF evaluation is one instance.
def Key : (n : Nat) → ((Fin n → Bool) → Bool) → Bool
  | 0, F => F Fin.elim0
  | n+1, F =>
    Key n (fun a => F (Fin.cases false a)) ||
    Key n (fun a => F (Fin.cases true a))

theorem key_correct (n : Nat) (F : (Fin n → Bool) → Bool) :
    Key n F = true ↔ ∃ a : Fin n → Bool, F a = true := by
  induction n with
  | zero =>
    constructor
    · intro h
      exact ⟨Fin.elim0, h⟩
    · rintro ⟨a, ha⟩
      have e : a = (Fin.elim0 : Fin 0 → Bool) := by
        funext i
        exact Fin.elim0 i
      simpa only [Key, ← e] using ha
  | succ n ih =>
    simp only [Key, Bool.or_eq_true, ih]
    constructor
    · rintro (⟨a, ha⟩ | ⟨a, ha⟩)
      · exact ⟨Fin.cases false a, ha⟩
      · exact ⟨Fin.cases true a, ha⟩
    · rintro ⟨a, ha⟩
      have e : Fin.cases (a 0) (fun i : Fin n => a i.succ) = a := by
        funext i
        refine Fin.cases ?_ (fun j => ?_) i <;> simp
      cases h : a 0 with
      | false =>
        left
        refine ⟨fun i => a i.succ, ?_⟩
        have ef : Fin.cases false (fun i : Fin n => a i.succ) = a := by
          simpa only [h] using e
        rw [ef]
        exact ha
      | true =>
        right
        refine ⟨fun i => a i.succ, ?_⟩
        have ef : Fin.cases true (fun i : Fin n => a i.succ) = a := by
          simpa only [h] using e
        rw [ef]
        exact ha

-- Same convention as Goldbach: stop exactly on failure of existence.
def machine (n : Nat) (F : (Fin n → Bool) → Bool) : BB1.Machine :=
  BB1.encode (!(Key n F))

theorem nonhalt_iff_sat (n : Nat) (F : (Fin n → Bool) → Bool) :
    (¬ ∃ t : Nat, (BB1.run (machine n F) t).halted = true) ↔
      ∃ a : Fin n → Bool, F a = true := by
  rw [← BB1.accepts_correct, machine, BB1.encode_correct, ← key_correct]
  cases Key n F <;> decide

theorem halt_iff_unsat (n : Nat) (F : (Fin n → Bool) → Bool) :
    (∃ t : Nat, (BB1.run (machine n F) t).halted = true) ↔
      ¬ ∃ a : Fin n → Bool, F a = true := by
  rw [← BB1.accepts_correct, machine, BB1.encode_correct, ← key_correct]
  cases Key n F <;> decide

theorem first_halt_iff_unsat (n : Nat) (F : (Fin n → Bool) → Bool) (t : Nat) :
    BB1.FirstHaltsAt (machine n F) t ↔
      t = 1 ∧ ¬ ∃ a : Fin n → Bool, F a = true := by
  rw [BB1.first_halt_iff, machine, BB1.encode_correct, ← key_correct]
  cases Key n F <;> simp

-- Full binary recursion tree leaf count; not a lower bound for all SAT solvers.
def fullLeaves : Nat → Nat
  | 0 => 1
  | n+1 => fullLeaves n + fullLeaves n

theorem fullLeaves_eq (n : Nat) : fullLeaves n = 2^n := by
  induction n with
  | zero => rfl
  | succ n ih => rw [fullLeaves, ih, pow_succ]; omega

-- For an oracle which returns false on every assignment, short circuiting
-- cannot skip the second branch. Count predicate evaluations in that case.
def falseCalls : Nat → Nat := fullLeaves

theorem falseCalls_eq (n : Nat) : falseCalls n = 2^n := fullLeaves_eq n

end BB1SAT

#print axioms BB1SAT.key_correct
#print axioms BB1SAT.nonhalt_iff_sat
#print axioms BB1SAT.halt_iff_unsat
#print axioms BB1SAT.first_halt_iff_unsat
#print axioms BB1SAT.fullLeaves_eq
