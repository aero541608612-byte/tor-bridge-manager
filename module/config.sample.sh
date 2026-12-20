# Tor AutoBridge 配置（复制到 /data/adb/tor-autobridge/config.sh 后生效）
# 修改后： sh /data/adb/modules/tor_autobridge/autobridge.sh stop 再重启模块/手机

# 每隔多少小时从 Moat 拉一次桥
REFRESH_HOURS=12

# 守护进程多久检查一次（秒）
CHECK_INTERVAL=600

# 单个候选桥允许 Tor 启动的时间（秒）
BOOTSTRAP_TIMEOUT=120

# 自动修复的最短间隔（秒），避免反复折腾
HEAL_COOLDOWN=1800

# 每种类型最多保存多少条候选桥
MAX_CANDIDATES=20

# 每次 heal 最多尝试多少条桥
MAX_TRY=4

# Moat 请求里的国家
MOAT_COUNTRY=cn
