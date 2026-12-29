rsync -avP server/ root@mts10.bbest.me:/root/apps/healthcare
ssh root@mts10.bbest.me "cd /root/apps/healthcare; docker compose up -d --build"