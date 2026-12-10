import FormalConjectures.Wikipedia.GoldbachConjecture
import Mathlib

/-!
Reduction only. The finite prime-pair checker gives the stop bit of
a BB(1) encoding. Both unbounded residue-class hypotheses remain open.
-/
namespace OMA.R_GoldbachConjecture_goldbach_R5

theorem nonhalt_correct (n : Nat) :
    (!decide (∃ p : Fin (n + 1), ∃ q : Fin (n + 1),
      Nat.Prime p.val ∧ Nat.Prime q.val ∧ n = p.val + q.val)) = false ↔
    ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q := by
  have h : (decide (∃ p : Fin (n + 1), ∃ q : Fin (n + 1),
      Nat.Prime p.val ∧ Nat.Prime q.val ∧ n = p.val + q.val)) = true ↔
      ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q := by
    rw [decide_eq_true_eq]
    constructor
    · rintro ⟨p, q, hp, hq, he⟩
      exact ⟨p.val, q.val, hp, hq, he⟩
    · rintro ⟨p, q, hp, hq, he⟩
      exact ⟨⟨p, by omega⟩, ⟨q, by omega⟩, hp, hq, he⟩
  rw [← h]
  cases (decide (∃ p : Fin (n + 1), ∃ q : Fin (n + 1),
      Nat.Prime p.val ∧ Nat.Prime q.val ∧ n = p.val + q.val)) <;> decide

def H1 : Prop :=
  ∀ k : Nat, (!decide (∃ p : Fin (4 * k + 5), ∃ q : Fin (4 * k + 5),
    Nat.Prime p.val ∧ Nat.Prime q.val ∧ 4 * k + 4 = p.val + q.val)) = false

def H2 : Prop :=
  ∀ k : Nat, (!decide (∃ p : Fin (4 * k + 7), ∃ q : Fin (4 * k + 7),
    Nat.Prime p.val ∧ Nat.Prime q.val ∧ 4 * k + 6 = p.val + q.val)) = false

theorem main : H1 → H2 → type_of% @GoldbachConjecture.goldbach := by
  intro h1 h2 n hn he
  obtain ⟨a, ha⟩ := he
  have hw : ∃ p q : Nat, Nat.Prime p ∧ Nat.Prime q ∧ n = p + q := by
    by_cases hm : n % 4 = 0
    · have e : n = 4 * (n / 4 - 1) + 4 := by omega
      obtain ⟨p, q, hp, hq, hs⟩ :=
        (nonhalt_correct (4 * (n / 4 - 1) + 4)).mp (h1 (n / 4 - 1))
      exact ⟨p, q, hp, hq, e.trans hs⟩
    · have e : n = 4 * (n / 4 - 1) + 6 := by omega
      obtain ⟨p, q, hp, hq, hs⟩ :=
        (nonhalt_correct (4 * (n / 4 - 1) + 6)).mp (h2 (n / 4 - 1))
      exact ⟨p, q, hp, hq, e.trans hs⟩
  obtain ⟨p, q, hp, hq, hs⟩ := hw
  exact ⟨p, q, Nat.prime_iff.mp hp, Nat.prime_iff.mp hq, hs⟩

end OMA.R_GoldbachConjecture_goldbach_R5
