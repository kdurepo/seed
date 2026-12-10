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

namespace GoldbachBB

def pairExists (n : Nat) : Bool :=
  decide (∃ p : Fin (n + 1), ∃ q : Fin (n + 1),
    Nat.Prime p.val ∧ Nat.Prime q.val ∧ n = p.val + q.val)

theorem pair_correct (n : Nat) :
    pairExists n = true ↔ ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q := by
  unfold pairExists
  rw [decide_eq_true_eq]
  constructor
  · rintro ⟨p, q, hp, hq, he⟩
    exact ⟨p.val, q.val, hp, hq, he⟩
  · rintro ⟨p, q, hp, hq, he⟩
    exact ⟨⟨p, by omega⟩, ⟨q, by omega⟩, hp, hq, he⟩

def machine (k : Nat) : BB1.Machine :=
  BB1.encode (!pairExists (2 * k + 4))

theorem machine_nonhalt (k : Nat) :
    (¬ ∃ t : Nat, (BB1.run (machine k) t).halted = true) ↔
    ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ 2 * k + 4 = p + q := by
  rw [← BB1.accepts_correct, machine, BB1.encode_correct, ← pair_correct]
  cases pairExists (2 * k + 4) <;> decide

/-- A scanner halts by stage k iff a counterexample was found among
the first k+1 even inputs. This is a finite executable decision. -/
def haltedBy (k : Nat) : Bool :=
  decide (∃ i : Fin (k + 1), BB1.accepts (machine i.val) = true)

theorem scanner_nonhalt :
    (∀ k : Nat, haltedBy k = false) ↔
    (∀ k : Nat, ¬ ∃ t : Nat, (BB1.run (machine k) t).halted = true) := by
  constructor
  · intro h k ht
    have ha := (BB1.accepts_correct (machine k)).mpr ht
    have hd : haltedBy k = true := by
      unfold haltedBy
      exact decide_eq_true ⟨⟨k, Nat.lt_succ_self k⟩, ha⟩
    have hf := h k
    rw [hd] at hf
    contradiction
  · intro h k
    cases he : haltedBy k with
    | false => rfl
    | true =>
      have hx : ∃ i : Fin (k + 1), BB1.accepts (machine i.val) = true := by
        simpa only [haltedBy, decide_eq_true_eq] using he
      obtain ⟨i, hi⟩ := hx
      exact False.elim (h i.val ((BB1.accepts_correct (machine i.val)).mp hi))

theorem goldbach_positive_iff :
    (∀ k : Nat, haltedBy k = false) ↔
      (∀ n : Nat, 2 < n → Even n → ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q) := by
  rw [scanner_nonhalt]
  constructor
  · intro h n hn he
    obtain ⟨a, ha⟩ := he
    have hn' : n = 2 * (a - 2) + 4 := by omega
    rw [hn']
    exact (machine_nonhalt (a - 2)).mp (h (a - 2))
  · intro h k
    apply (machine_nonhalt k).mpr
    apply h (2 * k + 4)
    · omega
    · exact ⟨k + 2, by omega⟩

end GoldbachBB

namespace BB1Progress

def step (n : Nat) : Nat := if Even n then n/2 else 3*n+1

theorem four_one (k : Nat) :
    (step^[3]) (4*k+1) = 3*k+1 := by
  have hodd : ¬ Even (4*k+1) := by
    rintro ⟨a, ha⟩
    omega
  have he1 : Even (12*k+4) := ⟨6*k+2, by omega⟩
  have he2 : Even (6*k+2) := ⟨3*k+1, by omega⟩
  have h1 : step (4*k+1) = 12*k+4 := by
    simp only [step, if_neg hodd]
    omega
  have h2 : step (12*k+4) = 6*k+2 := by
    simp only [step, if_pos he1]
    omega
  have h3 : step (6*k+2) = 3*k+1 := by
    simp only [step, if_pos he2]
    omega
  simp only [Function.iterate_succ_apply, Function.iterate_zero, id_eq, h1, h2, h3]

theorem four_one_descent (k : Nat) (hk : 0 < k) :
    (step^[3]) (4*k+1) < 4*k+1 := by
  rw [four_one]
  omega

theorem collatz_from_three_mod_four
    (h3 : ∀ k : Nat, ∃ t : Nat, (step^[t]) (4*k+3) = 1) :
    ∀ n : Nat, 0 < n → ∃ t : Nat, (step^[t]) n = 1 := by
  intro n
  induction n using Nat.strong_induction_on with
  | h n ih =>
    intro hn
    by_cases hn1 : n = 1
    · subst n
      exact ⟨0, rfl⟩
    by_cases he : n % 2 = 0
    · have hev : Even n := ⟨n/2, by omega⟩
      have hs : step n = n/2 := by simp [step, hev]
      obtain ⟨t, ht⟩ := ih (n/2) (by omega) (by omega)
      exact ⟨t+1, by simpa only [Function.iterate_succ_apply, hs] using ht⟩
    · by_cases hm : n % 4 = 1
      · have e : n = 4*(n/4)+1 := by omega
        have hs : (step^[3]) n = 3*(n/4)+1 := by
          calc
            (step^[3]) n = (step^[3]) (4*(n/4)+1) := congrArg (step^[3]) e
            _ = 3*(n/4)+1 := four_one _
        obtain ⟨t, ht⟩ := ih (3*(n/4)+1) (by omega) (by omega)
        exact ⟨t+3, by simpa only [Function.iterate_add_apply, hs] using ht⟩
      · have e : n = 4*(n/4)+3 := by omega
        obtain ⟨t, ht⟩ := h3 (n/4)
        exact ⟨t, by simpa only [← e] using ht⟩

theorem goldbach_4_bounded (k : Nat) (hk : k < 25) :
    GoldbachBB.pairExists (4*k+4) = true := by
  apply (GoldbachBB.pair_correct _).mpr
  interval_cases k
  · exact ⟨2, 2, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 5, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 7, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 13, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 17, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 19, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 23, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 29, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 31, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 37, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 41, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 43, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 47, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 53, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 53, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 61, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 61, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 67, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 73, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 73, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 79, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 83, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 89, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 89, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 97, by norm_num, by norm_num, by norm_num⟩

theorem goldbach_6_bounded (k : Nat) (hk : k < 25) :
    GoldbachBB.pairExists (4*k+6) = true := by
  apply (GoldbachBB.pair_correct _).mpr
  interval_cases k
  · exact ⟨3, 3, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 7, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 11, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 13, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 19, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 23, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 23, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 31, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 31, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 37, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 43, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 47, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 47, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 53, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 59, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 61, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 67, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 71, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 73, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 79, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨3, 83, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨7, 83, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 89, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨19, 79, by norm_num, by norm_num, by norm_num⟩
  · exact ⟨5, 97, by norm_num, by norm_num, by norm_num⟩

theorem goldbach_even_through_102 (n : Nat) (hn : 4 ≤ n)
    (hmax : n ≤ 102) (he : Even n) :
    GoldbachBB.pairExists n = true := by
  obtain ⟨a, ha⟩ := he
  by_cases hm : n % 4 = 0
  · have e : n = 4*(n/4-1)+4 := by omega
    calc
      GoldbachBB.pairExists n = GoldbachBB.pairExists (4*(n/4-1)+4) := congrArg GoldbachBB.pairExists e
      _ = true := goldbach_4_bounded _ (by omega)
  · have e : n = 4*(n/4-1)+6 := by omega
    calc
      GoldbachBB.pairExists n = GoldbachBB.pairExists (4*(n/4-1)+6) := congrArg GoldbachBB.pairExists e
      _ = true := goldbach_6_bounded _ (by omega)

def legendreBit (n : Nat) : Bool :=
  decide (∃ p : Fin ((n+1)^2), n^2 < p.val ∧ Nat.Prime p.val)

theorem legendre_bounded (n : Nat) (hn : 1 ≤ n) (hmax : n ≤ 25) :
    legendreBit n = true := by
  unfold legendreBit
  apply decide_eq_true
  interval_cases n
  · exact ⟨⟨2, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨5, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨11, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨17, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨29, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨37, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨53, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨67, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨83, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨101, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨127, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨149, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨173, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨197, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨227, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨257, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨293, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨331, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨367, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨401, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨443, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨487, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨541, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨577, by norm_num⟩, by norm_num, by norm_num⟩
  · exact ⟨⟨631, by norm_num⟩, by norm_num, by norm_num⟩

def candidateCount (X : Nat) : Nat :=
  ((Finset.range X).filter (fun p =>
      decide (Nat.Prime p ∧ ∀ d : Fin (p+3),
        2 ≤ d.val → d.val^10 ≤ p+2 → ¬ d.val ∣ p+2) = true)).card

def twinCount (X : Nat) : Nat :=
  ((Finset.range X).filter (fun p =>
      decide (Nat.Prime p ∧ Nat.Prime (p+2)) = true)).card

theorem twin_h1_bounded (K : Nat) (hk : K ≤ 5) :
    ∃ X : Nat, K ≤ candidateCount X := by
  have h : 5 ≤ candidateCount 30 := by decide
  exact ⟨30, le_trans hk h⟩

theorem twin_h2_bounded (B : Nat) :
    ∃ C : Nat, 0 < C ∧ ∀ X : Nat, X ≤ B →
      candidateCount X ≤ C * twinCount X + C := by
  refine ⟨B+1, by omega, ?_⟩
  intro X hx
  have hc : candidateCount X ≤ X := by
    unfold candidateCount
    calc
      _ ≤ (Finset.range X).card := Finset.card_le_card (Finset.filter_subset _ _)
      _ = X := Finset.card_range _
  omega

end BB1Progress

namespace BB1Encoding

def Stops (b : Bool) : Prop :=
  ∃ t : Nat, (BB1.run (BB1.encode b) t).halted = true

theorem stops_iff (b : Bool) : Stops b ↔ b = true := by
  unfold Stops
  rw [← BB1.accepts_correct, BB1.encode_correct]

theorem nonstops_iff (b : Bool) : (¬ Stops (!b)) ↔ b = true := by
  rw [stops_iff]
  cases b <;> decide

theorem neg_eq_false_iff (b : Bool) : (!b) = false ↔ b = true := by
  cases b <;> decide

theorem one_transition (b : Bool) :
    (BB1.run (BB1.encode b) 1).halted = b := rfl

theorem first_stop_iff (b : Bool) (t : Nat) :
    BB1.FirstHaltsAt (BB1.encode b) t ↔ t = 1 ∧ b = true := by
  rw [BB1.first_halt_iff, BB1.encode_correct]

-- The bit is produced by the original finite Goldbach checker.
def goldMachine (n : Nat) : BB1.Machine :=
  BB1.encode (!GoldbachBB.pairExists n)

theorem gold_point (n : Nat) :
    (¬ ∃ t : Nat, (BB1.run (goldMachine n) t).halted = true) ↔
      ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q := by
  change (¬ Stops (!GoldbachBB.pairExists n)) ↔ _
  rw [nonstops_iff, GoldbachBB.pair_correct]

theorem gold_h1_iff :
    (∀ k : Nat, ¬ ∃ t : Nat, (BB1.run (goldMachine (4*k+4)) t).halted = true) ↔
    (∀ k : Nat, (!decide (∃ p : Fin (4*k+5), ∃ q : Fin (4*k+5),
      Nat.Prime p.val ∧ Nat.Prime q.val ∧ 4*k+4 = p.val+q.val)) = false) := by
  change (∀ k : Nat, ¬ Stops (!GoldbachBB.pairExists (4*k+4))) ↔ _
  simp only [nonstops_iff, neg_eq_false_iff, GoldbachBB.pairExists]

theorem gold_h2_iff :
    (∀ k : Nat, ¬ ∃ t : Nat, (BB1.run (goldMachine (4*k+6)) t).halted = true) ↔
    (∀ k : Nat, (!decide (∃ p : Fin (4*k+7), ∃ q : Fin (4*k+7),
      Nat.Prime p.val ∧ Nat.Prime q.val ∧ 4*k+6 = p.val+q.val)) = false) := by
  change (∀ k : Nat, ¬ Stops (!GoldbachBB.pairExists (4*k+6))) ↔ _
  simp only [nonstops_iff, neg_eq_false_iff, GoldbachBB.pairExists]

theorem gold_bounded_nonhalt (n : Nat) (hn : 4 ≤ n)
    (hb : n ≤ 102) (he : Even n) :
    ¬ ∃ t : Nat, (BB1.run (goldMachine n) t).halted = true := by
  change ¬ Stops (!GoldbachBB.pairExists n)
  exact (nonstops_iff _).mpr (BB1Progress.goldbach_even_through_102 n hn hb he)

def legendreMachine (n : Nat) : BB1.Machine :=
  BB1.encode (!BB1Progress.legendreBit n)

theorem legendre_point (n : Nat) :
    (¬ ∃ t : Nat, (BB1.run (legendreMachine n) t).halted = true) ↔
      ∃ p ∈ Set.Ioo (n^2) ((n+1)^2), Nat.Prime p := by
  change (¬ Stops (!BB1Progress.legendreBit n)) ↔ _
  rw [nonstops_iff, BB1Progress.legendreBit, decide_eq_true_eq]
  constructor
  · rintro ⟨p, hp, hprime⟩
    exact ⟨p.val, ⟨hp, p.isLt⟩, hprime⟩
  · rintro ⟨p, hp, hprime⟩
    exact ⟨⟨p, hp.2⟩, hp.1, hprime⟩

theorem legendre_all_iff :
    (∀ n : Nat, 1 ≤ n → ¬ ∃ t : Nat,
      (BB1.run (legendreMachine n) t).halted = true) ↔
    (∀ n : Nat, 1 ≤ n →
      ∃ p ∈ Set.Ioo (n^2) ((n+1)^2), Nat.Prime p) := by
  simp only [legendre_point]

theorem legendre_bounded_nonhalt (n : Nat) (hn : 1 ≤ n) (hb : n ≤ 25) :
    ¬ ∃ t : Nat, (BB1.run (legendreMachine n) t).halted = true := by
  change ¬ Stops (!BB1Progress.legendreBit n)
  exact (nonstops_iff _).mpr (BB1Progress.legendre_bounded n hn hb)

def twinBit (p : Nat) : Bool := decide (Nat.Prime p ∧ Nat.Prime (p+2))

def candidateBit (p : Nat) : Bool :=
  decide (Nat.Prime p ∧ ∀ d : Fin (p+3),
    2 ≤ d.val → d.val^10 ≤ p+2 → ¬ d.val ∣ p+2)

def machineCount (b : Nat → Bool) (X : Nat) : Nat :=
  ((Finset.range X).filter (fun p =>
    (BB1.run (BB1.encode (b p)) 1).halted = true)).card

theorem machineCount_eq (b : Nat → Bool) (X : Nat) :
    machineCount b X = ((Finset.range X).filter (fun p => b p = true)).card := by
  rfl

theorem candidateCount_eq (X : Nat) :
    machineCount candidateBit X = BB1Progress.candidateCount X := by
  rfl

theorem twinCount_eq (X : Nat) :
    machineCount twinBit X = BB1Progress.twinCount X := by
  rfl

theorem twin_h1_iff :
    (∀ K : Nat, ∃ X : Nat, K ≤ machineCount candidateBit X) ↔
    (∀ K : Nat, ∃ X : Nat, K ≤ BB1Progress.candidateCount X) := by
  simp only [candidateCount_eq]

theorem twin_h2_iff :
    (∃ C : Nat, 0 < C ∧ ∀ X : Nat,
      machineCount candidateBit X ≤ C * machineCount twinBit X + C) ↔
    (∃ C : Nat, 0 < C ∧ ∀ X : Nat,
      BB1Progress.candidateCount X ≤ C * BB1Progress.twinCount X + C) := by
  simp only [candidateCount_eq, twinCount_eq]

theorem twin_point (p : Nat) :
    Stops (twinBit p) ↔ Nat.Prime p ∧ Nat.Prime (p+2) := by
  rw [stops_iff, twinBit, decide_eq_true_eq]

theorem twin_all_iff :
    {p : Nat | Stops (twinBit p)}.Infinite ↔
    {p : Nat | Nat.Prime p ∧ Nat.Prime (p+2)}.Infinite := by
  have e : {p : Nat | Stops (twinBit p)} =
      {p : Nat | Nat.Prime p ∧ Nat.Prime (p+2)} := by
    ext p
    simp only [Set.mem_setOf_eq, twin_point]
  rw [e]

def collatzBit (n t : Nat) : Bool :=
  decide ((BB1Progress.step^[t]) n = 1)

theorem collatz_point (n t : Nat) :
    Stops (collatzBit n t) ↔ (BB1Progress.step^[t]) n = 1 := by
  rw [stops_iff, collatzBit, decide_eq_true_eq]

theorem collatz_all_iff :
    (∀ n : Nat, 0 < n → ∃ t : Nat, Stops (collatzBit n t)) ↔
    (∀ n : Nat, 0 < n → ∃ t : Nat, (BB1Progress.step^[t]) n = 1) := by
  simp only [collatz_point]

theorem collatz_from_encoded_three_mod_four
    (h : ∀ k : Nat, ∃ t : Nat, Stops (collatzBit (4*k+3) t)) :
    ∀ n : Nat, 0 < n → ∃ t : Nat, Stops (collatzBit n t) := by
  apply collatz_all_iff.mpr
  apply BB1Progress.collatz_from_three_mod_four
  simpa only [collatz_point] using h

end BB1Encoding

#print axioms BB1Encoding.first_stop_iff
#print axioms BB1Encoding.gold_h1_iff
#print axioms BB1Encoding.gold_h2_iff
#print axioms BB1Encoding.gold_bounded_nonhalt
#print axioms BB1Encoding.legendre_all_iff
#print axioms BB1Encoding.legendre_bounded_nonhalt
#print axioms BB1Encoding.twin_h1_iff
#print axioms BB1Encoding.twin_h2_iff
#print axioms BB1Encoding.twin_all_iff
#print axioms BB1Encoding.collatz_all_iff
#print axioms BB1Encoding.collatz_from_encoded_three_mod_four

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

namespace BB1Unified

/-- All queries are finite; the outer quantifiers below are not erased. -/
inductive Query where
  | sat (n : Nat) (F : (Fin n → Bool) → Bool)
  | goldbach (n : Nat)
  | legendre (n : Nat)
  | twin (p : Nat)
  | sieve (p : Nat)
  | collatz (n t : Nat)

def Key : Query → Bool
  | .sat n F => BB1SAT.Key n F
  | .goldbach n => GoldbachBB.pairExists n
  | .legendre n => BB1Progress.legendreBit n
  | .twin p => BB1Encoding.twinBit p
  | .sieve p => BB1Encoding.candidateBit p
  | .collatz n t => BB1Encoding.collatzBit n t

def Meaning : Query → Prop
  | .sat n F => ∃ a : Fin n → Bool, F a = true
  | .goldbach n => ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q
  | .legendre n => ∃ p ∈ Set.Ioo (n^2) ((n+1)^2), Nat.Prime p
  | .twin p => Nat.Prime p ∧ Nat.Prime (p+2)
  | .sieve p => Nat.Prime p ∧ ∀ d : Fin (p+3),
      2 ≤ d.val → d.val^10 ≤ p+2 → ¬ d.val ∣ p+2
  | .collatz n t => (BB1Progress.step^[t]) n = 1

theorem key_correct (q : Query) : Key q = true ↔ Meaning q := by
  cases q with
  | sat n F => exact BB1SAT.key_correct n F
  | goldbach n => exact GoldbachBB.pair_correct n
  | legendre n =>
    change BB1Progress.legendreBit n = true ↔ _
    exact (BB1Encoding.nonstops_iff _).symm.trans
      (BB1Encoding.legendre_point n)
  | twin p => simp [Key, Meaning, BB1Encoding.twinBit]
  | sieve p => simp [Key, Meaning, BB1Encoding.candidateBit]
  | collatz n t => simp [Key, Meaning, BB1Encoding.collatzBit]

-- One fixed polarity for every query: witness found => stop.
def machine (q : Query) : BB1.Machine := BB1.encode (Key q)

def Halts (q : Query) : Prop :=
  ∃ t : Nat, (BB1.run (machine q) t).halted = true

theorem machine_correct (q : Query) : Halts q ↔ Meaning q := by
  change BB1Encoding.Stops (Key q) ↔ _
  rw [BB1Encoding.stops_iff, key_correct]

theorem first_stop (q : Query) (t : Nat) :
    BB1.FirstHaltsAt (machine q) t ↔ t = 1 ∧ Meaning q := by
  unfold machine
  rw [BB1Encoding.first_stop_iff, key_correct]

-- Also preserve the original counterexample-scanner polarity.
def counterMachine (q : Query) : BB1.Machine := BB1.encode (!(Key q))

theorem counter_correct (q : Query) :
    (¬ ∃ t : Nat, (BB1.run (counterMachine q) t).halted = true) ↔
    Meaning q := by
  change (¬ BB1Encoding.Stops (!(Key q))) ↔ _
  rw [BB1Encoding.nonstops_iff, key_correct]

theorem sat_iff (n : Nat) (F : (Fin n → Bool) → Bool) :
    Halts (.sat n F) ↔ ∃ a : Fin n → Bool, F a = true :=
  machine_correct _

-- Concrete CNF syntax; a sign of true is a positive literal.
abbrev CNF (n : Nat) := List (List (Fin n × Bool))

def evalCNF {n : Nat} (F : CNF n) (a : Fin n → Bool) : Bool :=
  F.all (fun clause => clause.any (fun lit => a lit.1 == lit.2))

theorem cnf_iff {n : Nat} (F : CNF n) :
    Halts (.sat n (evalCNF F)) ↔
      ∃ a : Fin n → Bool, evalCNF F a = true :=
  sat_iff _ _

theorem goldbach_iff :
    (∀ n : Nat, 2 < n → Even n → Halts (.goldbach n)) ↔
    (∀ n : Nat, 2 < n → Even n →
      ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q) := by
  simp only [machine_correct, Meaning]

theorem legendre_iff :
    (∀ n : Nat, 1 ≤ n → Halts (.legendre n)) ↔
    (∀ n : Nat, 1 ≤ n →
      ∃ p ∈ Set.Ioo (n^2) ((n+1)^2), Nat.Prime p) := by
  simp only [machine_correct, Meaning]

theorem twin_iff :
    {p : Nat | Halts (.twin p)}.Infinite ↔
    {p : Nat | Nat.Prime p ∧ Nat.Prime (p+2)}.Infinite := by
  have e : {p : Nat | Halts (.twin p)} =
      {p : Nat | Nat.Prime p ∧ Nat.Prime (p+2)} := by
    ext p
    simp only [Set.mem_setOf_eq, machine_correct, Meaning]
  rw [e]

theorem collatz_iff :
    (∀ n : Nat, 0 < n → ∃ t : Nat, Halts (.collatz n t)) ↔
    (∀ n : Nat, 0 < n → ∃ t : Nat,
      (BB1Progress.step^[t]) n = 1) := by
  simp only [machine_correct, Meaning]

-- CNF satisfiability is encoded exactly, but computing Key may be exponential.
-- No polynomial-time upper bound or solution to an open conjecture is claimed.

end BB1Unified

#print axioms BB1Unified.key_correct
#print axioms BB1Unified.machine_correct
#print axioms BB1Unified.first_stop
#print axioms BB1Unified.counter_correct
#print axioms BB1Unified.cnf_iff
#print axioms BB1Unified.goldbach_iff
#print axioms BB1Unified.legendre_iff
#print axioms BB1Unified.twin_iff
#print axioms BB1Unified.collatz_iff


namespace BBInfinite

/-- At index t, scan the first t+1 bits; this is a fuelled program,
not a claim that the whole scanner is a one-state Turing machine. -/
def scan (b : Nat → Bool) : Nat → Bool
  | 0 => b 0
  | t+1 => scan b t || b (t+1)

theorem scan_correct (b : Nat → Bool) (t : Nat) :
    scan b t = true ↔ ∃ i : Nat, i ≤ t ∧ b i = true := by
  induction t with
  | zero =>
    constructor
    · intro h
      exact ⟨0, le_rfl, h⟩
    · rintro ⟨i, hi, hb⟩
      have e : i = 0 := by omega
      subst i
      exact hb
  | succ t ih =>
    simp only [scan, Bool.or_eq_true, ih]
    constructor
    · rintro (⟨i, hi, hb⟩ | hb)
      · exact ⟨i, by omega, hb⟩
      · exact ⟨t+1, le_rfl, hb⟩
    · rintro ⟨i, hi, hb⟩
      by_cases h : i ≤ t
      · exact Or.inl ⟨i, h, hb⟩
      · have e : i = t+1 := by omega
        exact Or.inr (by simpa only [e] using hb)

/-- Each prefix is encoded into the previously verified BB(1) machine.
The unbounded scan itself may require arbitrarily many steps. -/
def Stops (b : Nat → Bool) : Prop :=
  ∃ t : Nat, BB1Encoding.Stops (scan b t)

theorem stops_iff (b : Nat → Bool) :
    Stops b ↔ ∃ i : Nat, b i = true := by
  constructor
  · rintro ⟨t, ht⟩
    obtain ⟨i, _, hi⟩ := (scan_correct b t).mp ((BB1Encoding.stops_iff _).mp ht)
    exact ⟨i, hi⟩
  · rintro ⟨i, hi⟩
    exact ⟨i, (BB1Encoding.stops_iff _).mpr ((scan_correct b i).mpr ⟨i, le_rfl, hi⟩)⟩

theorem no_counterexample (b : Nat → Bool) :
    (¬ Stops (fun i => !(b i))) ↔ ∀ i : Nat, b i = true := by
  rw [stops_iff]
  constructor
  · intro h i
    cases hi : b i with
    | true => rfl
    | false => exact False.elim (h ⟨i, by simp [hi]⟩)
  · intro h
    rintro ⟨i, hi⟩
    simp [h i] at hi

-- All eight official hypotheses, retaining their unbounded quantifiers.
theorem gold_h1 :
    (¬ Stops (fun k => !GoldbachBB.pairExists (4*k+4))) ↔
    (∀ k : Nat, (!decide (∃ p : Fin (4*k+5), ∃ q : Fin (4*k+5),
      Nat.Prime p.val ∧ Nat.Prime q.val ∧ 4*k+4 = p.val+q.val)) = false) := by
  rw [no_counterexample]
  simp only [GoldbachBB.pairExists, BB1Encoding.neg_eq_false_iff]

theorem gold_h2 :
    (¬ Stops (fun k => !GoldbachBB.pairExists (4*k+6))) ↔
    (∀ k : Nat, (!decide (∃ p : Fin (4*k+7), ∃ q : Fin (4*k+7),
      Nat.Prime p.val ∧ Nat.Prime q.val ∧ 4*k+6 = p.val+q.val)) = false) := by
  rw [no_counterexample]
  simp only [GoldbachBB.pairExists, BB1Encoding.neg_eq_false_iff]

theorem legendre_h1 :
    (¬ Stops (fun k => !BB1Progress.legendreBit (2*k+1))) ↔
    (∀ k : Nat, let n := 2*k+1
      (!decide (∃ p : Fin ((n+1)^2), n^2 < p.val ∧ Nat.Prime p.val)) = false) := by
  rw [no_counterexample]
  simp only [BB1Progress.legendreBit, BB1Encoding.neg_eq_false_iff]

theorem legendre_h2 :
    (¬ Stops (fun k => !BB1Progress.legendreBit (2*k+2))) ↔
    (∀ k : Nat, let n := 2*k+2
      (!decide (∃ p : Fin ((n+1)^2), n^2 < p.val ∧ Nat.Prime p.val)) = false) := by
  rw [no_counterexample]
  simp only [BB1Progress.legendreBit, BB1Encoding.neg_eq_false_iff]

theorem twin_h1 :
    (∀ K : Nat, Stops (fun X => decide (K ≤ BB1Progress.candidateCount X))) ↔
    (∀ K : Nat, ∃ X : Nat, K ≤ BB1Progress.candidateCount X) := by
  simp only [stops_iff, decide_eq_true_eq]

theorem twin_h2 :
    (∃ C : Nat, 0 < C ∧ ¬ Stops (fun X =>
      !decide (BB1Progress.candidateCount X ≤ C * BB1Progress.twinCount X + C))) ↔
    (∃ C : Nat, 0 < C ∧ ∀ X : Nat,
      BB1Progress.candidateCount X ≤ C * BB1Progress.twinCount X + C) := by
  simp only [no_counterexample, decide_eq_true_eq]

theorem collatz_h1 :
    (∀ k : Nat, Stops (fun t => BB1Encoding.collatzBit (4*k+1) t)) ↔
    (∀ k : Nat, ∃ t : Nat, decide ((BB1Progress.step^[t]) (4*k+1) = 1) = true) := by
  simp only [stops_iff, BB1Encoding.collatzBit]

theorem collatz_h2 :
    (∀ k : Nat, Stops (fun t => BB1Encoding.collatzBit (4*k+3) t)) ↔
    (∀ k : Nat, ∃ t : Nat, decide ((BB1Progress.step^[t]) (4*k+3) = 1) = true) := by
  simp only [stops_iff, BB1Encoding.collatzBit]

/-- If the scanner's halting time has a certified bound B, one prefix
suffices. For a concrete n-state TM, an exact BB(n) can give a bound on
its primitive transition count. This theorem does not compute BB(n),
compile the scanner to a TM, or supply such a bound. -/
theorem cutoff_correct (b : Nat → Bool) (B : Nat)
    (hbound : Stops b → ∃ t : Nat, t ≤ B ∧ scan b t = true) :
    Stops b ↔ scan b B = true := by
  constructor
  · intro hs
    obtain ⟨t, ht, hb⟩ := hbound hs
    obtain ⟨i, hi, hbi⟩ := (scan_correct b t).mp hb
    exact (scan_correct b B).mpr ⟨i, le_trans hi ht, hbi⟩
  · intro h
    exact ⟨B, (BB1Encoding.stops_iff _).mpr h⟩

/-- There is no fixed prefix length that decides all bit streams.
The counterexample can occur one index after any proposed cutoff. -/
theorem no_uniform_cutoff (B : Nat) :
    ∃ b : Nat → Bool, scan b B = false ∧ Stops b := by
  refine ⟨fun i => decide (i = B+1), ?_, ?_⟩
  · cases h : scan (fun i => decide (i = B+1)) B with
    | false => rfl
    | true =>
      obtain ⟨i, hi, hb⟩ := (scan_correct _ _).mp h
      have e : i = B+1 := of_decide_eq_true hb
      omega
  · apply (stops_iff _).mpr
    exact ⟨B+1, by simp⟩

end BBInfinite

#print axioms BBInfinite.scan_correct
#print axioms BBInfinite.stops_iff
#print axioms BBInfinite.no_counterexample
#print axioms BBInfinite.gold_h1
#print axioms BBInfinite.gold_h2
#print axioms BBInfinite.legendre_h1
#print axioms BBInfinite.legendre_h2
#print axioms BBInfinite.twin_h1
#print axioms BBInfinite.twin_h2
#print axioms BBInfinite.collatz_h1
#print axioms BBInfinite.collatz_h2
#print axioms BBInfinite.cutoff_correct
#print axioms BBInfinite.no_uniform_cutoff
