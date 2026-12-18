"""Current date and time tool in America/Chicago (Canyon, TX), registered in hub/tools.py."""

from datetime import datetime, timezone
from zoneinfo import ZoneInfo

from .tools import Tool

CHICAGO = ZoneInfo("America/Chicago")


async def _current_time(ctx, args):
    now = ctx.now() if ctx.hub is not None else datetime.now(timezone.utc)
    if now.tzinfo is None:
        now = now.replace(tzinfo=timezone.utc)
    local = now.astimezone(CHICAGO)
    return {
        "date": local.date().isoformat(),
        "time": local.strftime("%H:%M:%S"),
        "time_12h": local.strftime("%I:%M %p").lstrip("0"),
        "day_of_week": local.strftime("%A"),
        "timezone": "America/Chicago",
        "iso": local.isoformat(),
    }


CURRENT_TIME = Tool(
    name="current_time",
    description="Get the current local date and time in Canyon, TX (America/Chicago).",
    parameters={"type": "object", "properties": {}, "required": []},
    mutates=False,
    fn=_current_time,
)
