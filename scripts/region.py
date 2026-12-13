"""Convert a trusted OSM XML extract to an offline NEXUS walking network."""
import argparse
import datetime
import xml.etree.ElementTree as ET

WALK = {'pedestrian', 'footway', 'path', 'steps', 'living_street', 'residential'}

def allowed(t):
    return (t.get('highway') in WALK and t.get('access', 'yes') in ('yes', 'public', 'designated')
            and t.get('foot', 'yes') in ('yes', 'designated')
            and t.get('oneway:foot', 'no') == 'no'
            and not any(k in t for k in ('construction', 'hazard', 'military', 'barrier',
                                          'access:conditional', 'foot:conditional', 'opening_hours'))
            and t.get('area') != 'yes' and t.get('indoor') != 'yes')

def convert(path, dest, date):
    tree = ET.parse(path)
    nodes, places, blocked, ways = {}, [], set(), []
    def tags(element):
        return {e.get('k'): e.get('v') for e in element.findall('tag')}
    def add(t, point):
        name = t.get('name:uk') or t.get('name')
        if 'addr:street' in t:
            name = t['addr:street'] + ' ' + t.get('addr:housenumber', '')
        if name:
            places.append((*point, ' '.join(name.split())[:160]))
    for n in tree.findall('node'):
        key = n.get('id')
        point = nodes[key] = (n.get('lat'), n.get('lon'))
        t = tags(n)
        if not allowed(dict(t, highway='path')):
            blocked.add(key)
        elif 'amenity' in t or 'addr:street' in t or 'shop' in t or 'place' in t:
            add(t, point)
    for w in tree.findall('way'):
        t = tags(w)
        ids = [n.get('ref') for n in w.findall('nd')]
        if not ids or not all(i in nodes for i in ids):
            continue
        if allowed(t):
            add(t, nodes[ids[len(ids)//2]])
            run = []
            for key in ids + [None]:
                if key is None or key in blocked:
                    if len(run) > 1:
                        ways.append(run)
                    run = []
                else:
                    run.append(key)
        elif 'addr:street' in t or 'highway' in t:
            add(t, nodes[ids[0]])
    keys = dict.fromkeys(i for way in ways for i in way)
    if not keys:
        raise ValueError("No walkable network")
    with open(dest, 'w', encoding='utf-8', newline='\n') as out:
        print('NEXUS1', date, sep='\t', file=out)
        for index, i in enumerate(keys):
            keys[i] = index
            print('N', *nodes[i], sep='\t', file=out)
        for way in ways:
            print('W', *(keys[i] for i in way), sep='\t', file=out)
        for p in dict.fromkeys(places):
            print('P', *p, sep='\t', file=out)

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('osm')
    parser.add_argument('dest')
    parser.add_argument('--date', required=True, type=datetime.date.fromisoformat)
    a = parser.parse_args()
    convert(a.osm, a.dest, a.date)
