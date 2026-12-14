import asyncio

from app.db import get_db
from app.leagues import close_week_if_needed


def test_week_close_promotes_top_and_demotes_bottom(client, make_user):
    users = [make_user() for _ in range(12)]
    db = get_db()

    async def setup_and_close():
        for i, u in enumerate(users):
            await db.users.update_one({"_id": u["id"]}, {"$set": {"tier_index": 1}})
            await db.league_memberships.insert_one({"_id": f"m{u['id']}", "user_id": u["id"], "week": "2001-W01",
                                                    "tier_index": 1, "group_id": "2001-W01-1-1", "xp": 100 - i})
        await close_week_if_needed("2001-W02")
        await close_week_if_needed("2001-W02")  # a second call must not move anyone again
        return {u["id"]: (await db.users.find_one({"_id": u["id"]}))["tier_index"] for u in users}

    tiers = client.portal.call(setup_and_close)
    order = [tiers[u["id"]] for u in users]
    assert order[:5] == [2] * 5 and order[5:7] == [1, 1] and order[7:] == [0] * 5
