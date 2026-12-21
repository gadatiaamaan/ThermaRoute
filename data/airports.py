"""The airports ThermaRoute covers, and the facts about them that the raw data doesn't hold.

Coordinates and names come from OurAirports. Time zones are listed here because the flight data uses
local times without saying which zone they are in.

Pharma cool rooms: an airport is marked True if at least one cargo handler there runs a temperature-controlled
room for pharmaceuticals, which is true of all the large pharma gateways in this list. In ThermaRoute this
decides whether a shipment can wait out a delay indoors instead of on the ramp. They are example settings for
the simulation, not a survey of real facilities.
"""

AIRPORTS = {
    # code: (time zone, has a pharma cool room)
    "ATL": ("America/New_York", True),
    "BOS": ("America/New_York", True),
    "CLT": ("America/New_York", False),
    "DEN": ("America/Denver", False),
    "DFW": ("America/Chicago", True),
    "EWR": ("America/New_York", True),
    "IAH": ("America/Chicago", True),
    "IND": ("America/Indiana/Indianapolis", True),
    "JFK": ("America/New_York", True),
    "LAX": ("America/Los_Angeles", True),
    "MIA": ("America/New_York", True),
    "ORD": ("America/Chicago", True),
    "PHL": ("America/New_York", True),
    "PHX": ("America/Phoenix", False),
    "RDU": ("America/New_York", False),
    "SFO": ("America/Los_Angeles", True),
    "SEA": ("America/Los_Angeles", False),
}

CODES = sorted(AIRPORTS)
