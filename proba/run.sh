export RUNNER_TEMP=/tmp; mkdir -p wynik; bash test/ci.sh szybkie user sz_awarie.py; echo "kod $?"
