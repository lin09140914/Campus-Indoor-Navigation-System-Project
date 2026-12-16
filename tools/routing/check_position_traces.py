"""Replay the 11 saved traces through the app's version adapter and route planner."""
import os
from pathlib import Path
import subprocess


def main():
    root = Path(__file__).resolve().parents[2]
    wrapper = root / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    command = [str(wrapper)] if os.name == 'nt' else ['sh', str(wrapper)]
    # LocatedRoutingTest checks unknown versions and 4 floors x 3 modes.
    # Use Android's JSON loader so access restrictions cannot be lost in translation.
    subprocess.run(command + [
        ':app:testDebugUnitTest', '--tests',
        'com.example.campusindoornavigation.LocatedRoutingTest',
        '--rerun', '--console=plain',
    ], cwd=root, check=True)


if __name__ == '__main__':
    main()
