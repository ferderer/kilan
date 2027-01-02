"""Chooses versions while the requirements change with every choice.

In each round, every package gets the highest version that is asked for by the packages which the application reaches
with the versions of the round before. The first round starts with the lock file. It ends when a round changes nothing.
If a state comes back, no version is lowered any more.
"""
import random

APPLICATION = "application"


def line(version):
    return version[0]


def asked(store, chosen):
    """What the packages ask for that the application reaches with the chosen versions."""
    result, reached, open_ = {}, {APPLICATION}, [APPLICATION]
    while open_:
        name = open_.pop()
        for other, minimum in store[name, chosen[name]].items():
            result.setdefault(other, set()).add(minimum)
            if other in chosen and other not in reached:
                reached.add(other)
                open_.append(other)
    return result


def choose(store, lock={}):
    """Returns the chosen versions, the number of rounds, and whether a state came back."""
    chosen, seen, lowest = {APPLICATION: 0} | lock, [], {}
    came_back = False
    rounds = 0
    while True:
        rounds += 1
        following = {APPLICATION: 0}
        for name, minimums in asked(store, chosen).items():
            version = max(max(minimums), lowest.get(name, (0, 0)))
            if name in lock and line(lock[name]) == line(version):
                version = max(version, lock[name])
            following[name] = version
        if following == chosen:
            return chosen, rounds, came_back
        came_back = came_back or following in seen
        seen.append(following)
        if came_back:
            for name, version in following.items():
                lowest[name] = max(version, lowest.get(name, version)) if name != APPLICATION else 0
        chosen = following


def disagree(store, chosen):
    """Whether a package is asked for in another line than the chosen one. That is an error, and nothing is written."""
    return any(line(minimum) != line(chosen[name]) for name, minimums in asked(store, chosen).items() for minimum in minimums)


def invent(random_, circles):
    """A store with 12 packages of 6 versions. Without circles, a package asks only for those after it."""
    names = [f"p{number}" for number in range(12)]
    versions = [(1, 0), (1, 1), (1, 2), (1, 3), (2, 0), (2, 1)]
    store = {}
    for index, name in enumerate(names):
        others = [other for other in names if other != name] if circles else names[index + 1:]
        for version in versions:
            named = random_.sample(others, min(len(others), random_.randint(0, 3)))
            store[name, version] = {other: random_.choice(versions if random_.random() < 0.05 else versions[:4]) for other in named}
    store[APPLICATION, 0] = {name: random_.choice(versions[:3]) for name in random_.sample(names[:6], 3)}
    return store


print("a requirement disappears: a 1.0 asks for x 1.3, b asks for a 1.1, a 1.1 asks for x 1.1")
print("   ", choose({(APPLICATION, 0): {"a": (1, 0), "b": (1, 0)}, ("a", (1, 0)): {"x": (1, 3)},
                     ("a", (1, 1)): {"x": (1, 1)}, ("b", (1, 0)): {"a": (1, 1)}, ("x", (1, 1)): {}, ("x", (1, 3)): {}}))
print("a dependency is turned around: a 1.0 asks for b 1.1, b 1.1 for a 1.1, a 1.1 no longer for b")
print("   ", choose({(APPLICATION, 0): {"a": (1, 0), "b": (1, 0)}, ("a", (1, 0)): {"b": (1, 1)}, ("a", (1, 1)): {},
                     ("b", (1, 0)): {}, ("b", (1, 1)): {"a": (1, 1)}}))

for circles in (False, True):
    random_, stores = random.Random(1), 20_000
    came_back = most = changed = valid = 0
    for _ in range(stores):
        store = invent(random_, circles)
        chosen, rounds, repeated = choose(store)
        came_back += repeated
        most = max(most, rounds)
        first = asked(store, {APPLICATION: 0})
        changed += any(chosen.get(name) != max(minimums) for name, minimums in first.items())
        wanted = asked(store, chosen)
        assert wanted.keys() | {APPLICATION} == chosen.keys()
        assert all(chosen[name] >= max(minimums) for name, minimums in wanted.items())
        assert repeated or all(chosen[name] == max(minimums) for name, minimums in wanted.items())
        if disagree(store, chosen):
            continue
        valid += 1
        assert choose(store, chosen)[0] == chosen, "the lock file changes although nothing else did"
        # afterwards, the application asks for one package more
        added = store | {(APPLICATION, 0): store[APPLICATION, 0] | {"p11": (1, 2)}}
        after = choose(added, chosen)[0]
        assert all(after[name] >= max(minimums) for name, minimums in asked(added, after).items())
    print(f"{'with' if circles else 'without'} circles between names, {stores} invented stores: a state came back in "
          f"{came_back}, at most {most} rounds, a version from the first round changed in {changed}, "
          f"{valid} without a disagreement")
