import OMAStatements.S_mo_448115
import Mathlib

open OMA.S_mo_448115

theorem OMA.solution : type_of% @OMA.S_mo_448115.main := by
  classical
  intro V _ G
  let lift : PerfectMatchings G → PerfectMatchings (doubleSubdivision G) := fun M => by
    let f := M.val
    have ha (u : V) : G.Adj u (f u) := (M.property u).1
    have hi (u : V) : f (f u) = u := (M.property u).2
    let d (u : V) : G.Dart := ⟨(u, f u), ha u⟩
    let g : V ⊕ G.Dart → V ⊕ G.Dart := fun
      | .inl u => .inr (d u)
      | .inr e => if f e.fst = e.snd then .inl e.fst else .inr e.symm
    have deq (e : G.Dart) (h : f e.fst = e.snd) : d e.fst = e := by
      apply SimpleGraph.Dart.ext
      apply Prod.ext
      · rfl
      · exact h
    refine ⟨g, ?_⟩
    rintro (u | e)
    · constructor
      · rfl
      · change g (.inr (d u)) = .inl u
        simp [g, d]
    · by_cases h : f e.fst = e.snd
      · have hg : g (.inr e) = .inl e.fst := by simp [g, h]
        rw [hg]
        constructor
        · rfl
        · change Sum.inr (d e.fst) = Sum.inr e
          rw [deq e h]
      · have hs : f e.symm.fst ≠ e.symm.snd := by
          intro hs
          change f e.snd = e.fst at hs
          have hh := hi e.snd
          rw [hs] at hh
          exact h hh
        have hg : g (.inr e) = .inr e.symm := by simp [g, h]
        rw [hg]
        constructor
        · rfl
        · change g (.inr e.symm) = .inr e
          simp only [g, if_neg hs, SimpleGraph.Dart.symm_symm]
  have hInject : Function.Injective lift := by
    intro A B h
    apply Subtype.ext
    funext u
    have hu := congrArg (fun M : PerfectMatchings (doubleSubdivision G) =>
      M.val (.inl u)) h
    change Sum.inr (⟨(u, A.val u), (A.property u).1⟩ : G.Dart) =
      Sum.inr (⟨(u, B.val u), (B.property u).1⟩ : G.Dart) at hu
    exact congrArg (fun d : G.Dart => d.snd) (Sum.inr.inj hu)
  have hSurj : Function.Surjective lift := by
    intro M
    let m := M.val
    have hAdj (w : V ⊕ G.Dart) : SubAdj G w (m w) := (M.property w).1
    have hInv (w : V ⊕ G.Dart) : m (m w) = w := (M.property w).2
    have hex (u : V) : ∃ e : G.Dart, m (.inl u) = .inr e := by
      cases h : m (.inl u) with
      | inl v =>
        have h0 := hAdj (.inl u)
        rw [h] at h0
        exact False.elim h0
      | inr e => exact ⟨e, rfl⟩
    let d (u : V) := Classical.choose (hex u)
    have hd (u : V) : m (.inl u) = .inr (d u) := Classical.choose_spec (hex u)
    have hfst (u : V) : (d u).fst = u := by
      have h := hAdj (.inl u)
      rw [hd u] at h
      exact h
    have hdback (u : V) : m (.inr (d u)) = .inl u := by
      have h := hInv (.inl u)
      rw [hd u] at h
      exact h
    have hsymm (u : V) : d (d u).snd = (d u).symm := by
      cases h : m (.inr (d u).symm) with
      | inl v =>
        have hh := hAdj (.inr (d u).symm)
        rw [h] at hh
        change (d u).snd = v at hh
        have hv := hInv (.inr (d u).symm)
        rw [h, ← hh, hd] at hv
        exact Sum.inr.inj hv
      | inr e =>
        have he := hAdj (.inr (d u).symm)
        rw [h] at he
        change e = (d u).symm.symm at he
        rw [SimpleGraph.Dart.symm_symm] at he
        have hv := hInv (.inr (d u).symm)
        rw [h, he, hdback] at hv
        cases hv
    let f : V → V := fun u => (d u).snd
    have hfAdj (u : V) : G.Adj u (f u) := by
      change G.Adj u (d u).snd
      simpa only [hfst u] using (d u).adj
    have hfInv (u : V) : f (f u) = u := by
      change (d (d u).snd).snd = u
      rw [hsymm u]
      exact hfst u
    let F : PerfectMatchings G := ⟨f, fun u => ⟨hfAdj u, hfInv u⟩⟩
    have eqdart (u : V) : (⟨(u, f u), hfAdj u⟩ : G.Dart) = d u := by
      apply SimpleGraph.Dart.ext
      apply Prod.ext
      · exact (hfst u).symm
      · rfl
    refine ⟨F, Subtype.ext ?_⟩
    funext w
    cases w with
    | inl u =>
      change Sum.inr (⟨(u, f u), hfAdj u⟩ : G.Dart) = m (.inl u)
      rw [eqdart u, hd u]
    | inr e =>
      change (if f e.fst = e.snd then Sum.inl e.fst else Sum.inr e.symm) = m (.inr e)
      by_cases h : f e.fst = e.snd
      · rw [if_pos h]
        have he : d e.fst = e := by
          apply SimpleGraph.Dart.ext
          apply Prod.ext
          · exact hfst e.fst
          · exact h
        calc
          Sum.inl e.fst = m (.inr (d e.fst)) := (hdback e.fst).symm
          _ = m (.inr e) := congrArg (fun x => m (.inr x)) he
      · rw [if_neg h]
        cases hh : m (.inr e) with
        | inl u =>
          have h0 := hAdj (.inr e)
          rw [hh] at h0
          change e.fst = u at h0
          have h1 := hInv (.inr e)
          rw [hh, ← h0, hd] at h1
          have h2 : d e.fst = e := Sum.inr.inj h1
          exact False.elim (h (congrArg (fun x : G.Dart => x.snd) h2))
        | inr e' =>
          have h0 := hAdj (.inr e)
          rw [hh] at h0
          change e' = e.symm at h0
          exact congrArg Sum.inr h0.symm
  exact (Nat.card_congr (Equiv.ofBijective lift ⟨hInject, hSurj⟩)).symm
