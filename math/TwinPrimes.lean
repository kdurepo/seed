import FormalConjectures.Wikipedia.TwinPrimes
import Mathlib

/-!
Finite candidate counting with BB(1) halt-bit predicates.
H1: arbitrarily many primes p with p+2 free of small factors.
H2: a uniform bound of the candidate count in terms of actual twins.
Both are hypotheses, not established estimates. No speedup is claimed.
-/
namespace OMA.R_TwinPrimes_twin_primes_R3

def H1 : Prop :=
  ∀ K : Nat, ∃ X : Nat,
    K ≤ ((Finset.range X).filter (fun p =>
      decide (Nat.Prime p ∧ ∀ d : Fin (p+3),
        2 ≤ d.val → d.val^10 ≤ p+2 → ¬ d.val ∣ p+2) = true)).card

def H2 : Prop :=
  ∃ C : Nat, 0 < C ∧ ∀ X : Nat,
    ((Finset.range X).filter (fun p =>
      decide (Nat.Prime p ∧ ∀ d : Fin (p+3),
        2 ≤ d.val → d.val^10 ≤ p+2 → ¬ d.val ∣ p+2) = true)).card ≤
    C * ((Finset.range X).filter (fun p =>
      decide (Nat.Prime p ∧ Nat.Prime (p+2)) = true)).card + C

theorem main : H1 → H2 → type_of% @TwinPrimes.twin_primes := by
  intro h1 h2
  obtain ⟨C, _, hC⟩ := h2
  rw [Set.infinite_iff_exists_gt]
  intro M
  by_cases h : ∃ p : Nat, M < p ∧ Nat.Prime p ∧ Nat.Prime (p+2)
  · obtain ⟨p, hp, hpp, hpq⟩ := h
    exact ⟨p, ⟨Nat.prime_iff.mp hpp, Nat.prime_iff.mp hpq⟩, hp⟩
  · obtain ⟨X, hX⟩ := h1 (C*(M+1)+C+1)
    have hsub : ((Finset.range X).filter (fun p =>
        decide (Nat.Prime p ∧ Nat.Prime (p+2)) = true)) ⊆
        Finset.range (M+1) := by
      intro p hp
      have hprime := decide_eq_true_eq.mp (Finset.mem_filter.mp hp).2
      apply Finset.mem_range.mpr
      by_contra hn
      exact h ⟨p, by omega, hprime.1, hprime.2⟩
    have hc := Finset.card_le_card hsub
    rw [Finset.card_range] at hc
    have hm := Nat.mul_le_mul_left C hc
    have hb := hC X
    omega

end OMA.R_TwinPrimes_twin_primes_R3
