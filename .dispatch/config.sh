LINEAR_TEAM="SCA"
GH_REPO="pcold/gradle-conventions"
PROMPT_FILE="$REPO_DIR/.dispatch/prompt.md"
GATES='"$DISPATCH_ENGINE/build-lock.sh" ./gradlew check'
LOCAL_REVIEW=".github/workflows/claude-review.yml"

BRANCH_PREFIX="disp"
MAX_JOBS=3
MODEL="opus"
BUILD_LOCK="/tmp/uni-gradle.lock"
SLOT_DIR="$HOME/.dispatch-slots"
MACHINE_MAX_JOBS=6
