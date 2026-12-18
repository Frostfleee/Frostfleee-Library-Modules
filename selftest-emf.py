"""Downloads what selftest.sh's EMF mode installs: Entity Model Features and Entity Texture Features for one loader and
game version, and the test resource packs (Fresh Animations and AL's packs), into a cache folder. Prints the files.

Usage: python selftest-emf.py <fabric|neoforge|forge> <game version> <cache folder>
"""
import json
import sys
import urllib.request
from pathlib import Path

UA = {'User-Agent': 'frostfleee-library-modules-selftest'}
PACKS = ['fresh-animations', 'als-zombies-revamped-x-fresh-animations', 'als-skeletons-revamped-x-fresh-animations', 'als-creepers-revamped',
         'als-enderman-revamped-x-fresh-animations', 'als-spiders-revamped-x-fresh-animations', 'als-piglins-revamped-x-fresh-animations']


def versions(slug):
    return json.load(urllib.request.urlopen(urllib.request.Request(f'https://api.modrinth.com/v2/project/{slug}/version', headers=UA)))


def download(version, cache):
    f = next((x for x in version['files'] if x['primary']), version['files'][0])
    target = cache / f['filename']
    if not target.exists():
        with urllib.request.urlopen(urllib.request.Request(f['url'], headers=UA)) as r:
            target.write_bytes(r.read())
    return target


# The cached file each project fell back to when Modrinth cannot be reached: the newest one with the right name.
CACHED = {'entity-model-features': 'entity_model_features-*-{game}-{loader}.jar', 'entitytexturefeatures': 'entity_texture_features-*-{game}-{loader}.jar'}


def cached(folder, pattern):
    found = sorted(folder.glob(pattern), key=lambda f: f.stat().st_mtime)
    return found[-1] if found else None


def main():
    loader, game, cache = sys.argv[1], sys.argv[2], Path(sys.argv[3])
    (cache / 'mods').mkdir(parents=True, exist_ok=True)
    (cache / 'packs').mkdir(parents=True, exist_ok=True)
    for slug in ('entity-model-features', 'entitytexturefeatures'):
        try:
            match = [v for v in versions(slug) if loader in v['loaders'] and game in v['game_versions']]
        except OSError as e:
            # A moment without the network must not fail the test: the files from the last run are used.
            file = cached(cache / 'mods', CACHED[slug].format(game=game, loader=loader))
            if file is None:
                raise SystemExit(f'Modrinth not reachable ({e}) and no cached {slug} for {loader} {game}')
            print('mod', file.name)
            continue
        if not match:
            raise SystemExit(f'no {slug} for {loader} {game}')
        print('mod', download(match[0], cache / 'mods').name)
    packs = []
    try:
        for slug in PACKS:
            packs.append(download(versions(slug)[0], cache / 'packs').name)
    except OSError as e:
        packs = sorted(f.name for f in (cache / 'packs').glob('*.zip'))
        if not packs:
            raise SystemExit(f'Modrinth not reachable ({e}) and no cached packs')
    # Listed lowest first, as the game's options list them: Fresh Animations at the bottom, AL's packs (made to go on
    # top of it) above it.
    for name in sorted(packs, key=lambda n: (not n.startswith('FreshAnimations'), n)):
        print('pack', name)


if __name__ == '__main__':
    main()
