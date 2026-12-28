// Writes app/src/tv/assets/anime-map.tsv: which MyAnimeList entry an episode belongs to, for AniSkip (core/AnimeMap.kt).
//   node scripts/anime-map.js
// From https://github.com/Fribb/anime-lists (ODbL 1.0), with the offsets of split seasons from https://github.com/Anime-Lists/anime-lists.
const fs = require('fs'), path = require('path');

const get = async (url) => {
    const response = await fetch(url);
    if (!response.ok) throw new Error(`${response.status} ${url}`);
    return response.text();
};

(async () => {
    const [json, xml] = await Promise.all([
        get('https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-full.json'),
        get('https://raw.githubusercontent.com/Anime-Lists/anime-lists/master/anime-list-master.xml'),
    ]);
    const anidb = new Map();
    for (const [tag] of xml.matchAll(/<anime [^>]*>/g)) {
        const attribute = (name) => (new RegExp(` ${name}="([^"]*)"`).exec(tag) || [])[1];
        anidb.set(Number(attribute('anidbid')), { season: attribute('defaulttvdbseason'), offset: Number(attribute('episodeoffset')) || 0 });
    }

    const entries = JSON.parse(json).filter((x) => x.mal_id && ['TV', 'ONA', 'OVA', 'SPECIAL'].includes(x.type)).map((x) => {
        const list = anidb.get(x.anidb_id);
        const season = list && list.season || x.season && x.season.tvdb;
        const imdb = (x.imdb_id || []).filter((id) => /^tt\d+$/.test(id));
        // Season 0 is specials, numbered differently everywhere.
        const known = imdb.length > 0 && season !== undefined && season !== null && String(season) !== '0';
        return { mal: x.mal_id, kitsu: x.kitsu_id || '', tv: x.type === 'TV', imdb: known ? imdb : [], season: known ? String(season) : '', offset: list ? list.offset : 0 };
    });

    // Two entries for the same episodes: the series beats extras; two series (or two extras) can't be told apart.
    const places = new Map();
    for (const entry of entries) for (const id of entry.imdb) {
        const key = [id, entry.season, entry.offset].join('\t');
        places.set(key, [...(places.get(key) || []), entry]);
    }
    const rows = [];
    let unclear = 0;
    for (const [key, all] of places) {
        const best = all.some((e) => e.tv) ? all.filter((e) => e.tv) : all;
        if (best.length === 1) rows.push([key, best[0].mal, best[0].kitsu].join('\t'));
        else unclear++;
    }
    // Known to MyAnimeList and Kitsu only.
    for (const entry of entries) if (entry.imdb.length === 0 && entry.kitsu) rows.push(['', '', '', entry.mal, entry.kitsu].join('\t'));
    if (rows.length < 5000) throw new Error(`Only ${rows.length} rows, not saved`);

    const file = path.join(__dirname, '..', 'app', 'src', 'tv', 'assets', 'anime-map.tsv');
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, '# imdb, season (a: numbered across seasons), first episode - 1, MyAnimeList, Kitsu. Made by scripts/anime-map.js from Fribb/anime-lists. Licence: ODbL 1.0\n' + rows.sort().join('\n') + '\n');
    console.log(`${rows.length} rows (${rows.filter((r) => r.startsWith('tt')).length} with IMDb), ${unclear} unclear, ${Math.round(fs.statSync(file).size / 1024)} KB`);
})().catch((e) => { console.error(e.message); process.exit(1); });
