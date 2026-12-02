# Impostazioni di dmgbuild per il dmg di Horizon Kinect (finestra con sfondo e icone al loro posto).
# Uso: dmgbuild -s mac/dmg-settings.py -D app=… -D background=….tiff -D volicon=….icns "Horizon Kinect" out.dmg
import os

app = defines["app"]
format = "UDZO"
filesystem = "HFS+"
files = [app]
symlinks = {"Applicazioni": "/Applications"}
icon = defines["volicon"]
background = defines["background"]

window_rect = ((240, 160), (640, 400))
default_view = "icon-view"
show_status_bar = False
show_tab_view = False
show_toolbar = False
show_pathbar = False
show_sidebar = False
show_icon_preview = False
include_icon_view_settings = True
arrange_by = None
icon_size = 112
text_size = 13
label_pos = "bottom"
icon_locations = {os.path.basename(app): (160, 210), "Applicazioni": (480, 210)}
