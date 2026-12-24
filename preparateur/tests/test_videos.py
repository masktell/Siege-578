from siege578.videos import URL_COMPTE_RENDU, adresses_videos

VIDEO = "https://videos-diffusion.assemblee-nationale.fr/videos/definst/mp4/hemi_{}.smil/master.m3u8"


def test_seules_les_videos_en_ligne_sont_gardees():
    site = {
        URL_COMPTE_RENDU.format("CR1"): f'<button data-content="{VIDEO.format(1)}"></button>', VIDEO.format(1): "#EXTM3U\n",
        URL_COMPTE_RENDU.format("CR2"): f'<button data-content="{VIDEO.format(2)}"></button>',  # retirée
        URL_COMPTE_RENDU.format("CR3"): '<a href="https://exemple.fr/film.m3u8"></a>',
    }

    def lire(url):
        if url.endswith("CR4"):
            raise OSError("panne")
        return site.get(url, "")

    assert adresses_videos({f"S{i}": f"CR{i}" for i in range(1, 6)}, lire) == {"S1": VIDEO.format(1)}
