import FormalConjectures.Wikipedia.CollatzConjecture
import Mathlib

/-! Pointwise BB(1) halt-bit encoding of bounded Collatz runs.
Even starts reduce to smaller starts; the two odd classes remain open.
This is a reduction, not a solution. -/
namespace OMA.R_CollatzConjecture_collatz_conjecture_R5

open CollatzConjecture

def H1 : Prop :=
  ∀ k : Nat, ∃ t : Nat,
    decide ((collatzStep^[t]) (4*k+1) = 1) = true

def H2 : Prop :=
  ∀ k : Nat, ∃ t : Nat,
    decide ((collatzStep^[t]) (4*k+3) = 1) = true

theorem main : H1 → H2 → type_of% @CollatzConjecture.collatz_conjecture := by
  intro h1 h2 n
  induction n using Nat.strong_induction_on with
  | h n ih =>
    intro hn
    by_cases he : n % 2 = 0
    · have hev : Even n := ⟨n/2, by omega⟩
      obtain ⟨t, ht⟩ := ih (n/2) (by omega) (by omega)
      refine ⟨t+1, ?_⟩
      rw [Function.iterate_succ_apply, collatzStep, if_pos hev]
      exact ht
    · by_cases hm : n % 4 = 1
      · have e : n = 4*(n/4)+1 := by omega
        obtain ⟨t, ht⟩ := h1 (n/4)
        exact ⟨t, by rw [e]; exact decide_eq_true_eq.mp ht⟩
      · have e : n = 4*(n/4)+3 := by omega
        obtain ⟨t, ht⟩ := h2 (n/4)
        exact ⟨t, by rw [e]; exact decide_eq_true_eq.mp ht⟩

end OMA.R_CollatzConjecture_collatz_conjecture_R5
