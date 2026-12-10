#!/system/bin/sh
# SBoost AI - early boot: intentionally a no-op since v0.1.2.
# v0.1.x set ro.lmk.* props here to make lmkd more patient; on a 4GB
# phone that lets memory pressure build until direct-reclaim stalls
# feel like a freeze. Stock vendor LMKD tuning stays in charge.
exit 0
