import FormalConjectures.Wikipedia.LegendreConjecture
import Mathlib

/-! A finite BB(1) stop-bit checker, split by the parity of the
square-interval index. Both hypotheses remain open. -/
namespace OMA.R_LegendreConjecture_legendre_conjecture_R2

theorem interval_correct (n : Nat) :
    (!decide (∃ p : Fin ((n + 1)^2),
      n^2 < p.val ∧ Nat.Prime p.val)) = false ↔
      ∃ p ∈ Set.Ioo (n^2) ((n + 1)^2), Nat.Prime p := by
  have h : (decide (∃ p : Fin ((n + 1)^2),
      n^2 < p.val ∧ Nat.Prime p.val)) = true ↔
      ∃ p ∈ Set.Ioo (n^2) ((n + 1)^2), Nat.Prime p := by
    rw [decide_eq_true_eq]
    constructor
    · rintro ⟨p, hp, hprime⟩
      exact ⟨p.val, ⟨hp, p.isLt⟩, hprime⟩
    · rintro ⟨p, hp, hprime⟩
      exact ⟨⟨p, hp.2⟩, hp.1, hprime⟩
  rw [← h]
  cases (decide (∃ p : Fin ((n + 1)^2),
    n^2 < p.val ∧ Nat.Prime p.val)) <;> decide

def H1 : Prop :=
  ∀ k : Nat, let n := 2*k+1
    (!decide (∃ p : Fin ((n+1)^2),
      n^2 < p.val ∧ Nat.Prime p.val)) = false

def H2 : Prop :=
  ∀ k : Nat, let n := 2*k+2
    (!decide (∃ p : Fin ((n+1)^2),
      n^2 < p.val ∧ Nat.Prime p.val)) = false

theorem main : H1 → H2 → type_of% @LegendreConjecture.legendre_conjecture := by
  intro h1 h2 n hn
  by_cases he : n % 2 = 0
  · have e : n = 2*(n/2-1)+2 := by omega
    rw [e]
    exact (interval_correct _).mp (h2 (n/2-1))
  · have e : n = 2*(n/2)+1 := by omega
    rw [e]
    exact (interval_correct _).mp (h1 (n/2))

end OMA.R_LegendreConjecture_legendre_conjecture_R2
