from siege578.consignes import README, mettre_a_jour


def test_le_readme_montre_les_consignes_reellement_envoyees():
    """En cas d'échec : `python -m siege578.consignes` depuis `preparateur`."""
    readme = README.read_text(encoding="utf-8")
    assert mettre_a_jour(readme) == readme
