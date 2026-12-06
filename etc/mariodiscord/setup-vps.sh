#!/bin/sh
# One-time setup of an Ubuntu 24.04 server for MarioDiscord. Run as root. Safe to run again.
set -e
export DEBIAN_FRONTEND=noninteractive

apt-get update
apt-get -y upgrade
apt-get -y install openjdk-21-jre-headless fonts-dejavu-core unattended-upgrades ufw fail2ban

# Security updates install by themselves.
cat > /etc/apt/apt.conf.d/20auto-upgrades <<EOF
APT::Periodic::Update-Package-Lists "1";
APT::Periodic::Unattended-Upgrade "1";
EOF

# Key logins only.
mkdir -p /etc/ssh/sshd_config.d
cat > /etc/ssh/sshd_config.d/50-keys-only.conf <<EOF
PasswordAuthentication no
KbdInteractiveAuthentication no
PermitRootLogin prohibit-password
EOF
systemctl reload ssh || systemctl reload sshd || true

# Firewall: only SSH comes in.
ufw allow OpenSSH
ufw --force enable

# A little swap, so updates and Java fit in 1 GB.
if [ ! -f /swapfile ]; then
    fallocate -l 1G /swapfile
    chmod 600 /swapfile
    mkswap /swapfile
    swapon /swapfile
    echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

# The bot's own user and folder.
id mariodiscord >/dev/null 2>&1 || useradd --system --home /opt/mariodiscord --shell /usr/sbin/nologin mariodiscord
mkdir -p /opt/mariodiscord/data
chown -R mariodiscord:mariodiscord /opt/mariodiscord/data
chmod 750 /opt/mariodiscord /opt/mariodiscord/data
chown root:mariodiscord /opt/mariodiscord

cp "$(dirname "$0")/mariodiscord.service" /etc/systemd/system/mariodiscord.service
install -m 755 "$(dirname "$0")/mariodiscord-token" /usr/local/bin/mariodiscord-token
systemctl daemon-reload
systemctl enable mariodiscord
echo "Setup done. Next: mariodiscord-token"
