# Pearl

A Metal renderer for Minecraft on Apple silicon. Shader packs, Sodium and other mods run on top of it.

![The same view without and with a shader pack](docs/demo/before-after.webp)

Experimental, for Fabric and Minecraft Java Edition 26.4.1. [Using Pearl](USING.md) · [What works](COMPATIBILITY.md) · [Building it](DEVELOPMENT.md)

## Shader packs

<table>
<tr>
<td width="50%"><img src="docs/demo/bsl.jpg" alt="A cherry grove in BSL"><br>BSL</td>
<td width="50%"><img src="docs/demo/photon.jpg" alt="A frozen mountain in Photon"><br>Photon</td>
</tr>
<tr>
<td width="50%"><img src="docs/demo/bliss.jpg" alt="A village in Bliss"><br>Bliss</td>
<td width="50%"><img src="docs/demo/meadow.jpg" alt="A meadow in Solas"><br>Solas</td>
</tr>
<tr>
<td width="50%"><img src="docs/demo/nether.jpg" alt="The Nether in BSL"><br>The Nether, BSL</td>
<td width="50%"><img src="docs/demo/solas.jpg" alt="An End city in Solas"><br>The End, Solas</td>
</tr>
</table>

58 packs were tried with their default settings. All of them load, and nearly all look right. The gaps are listed [pack by pack](COMPATIBILITY.md#shader-packs-tried).

## Mods

![Animals, tents, a farm, waystones and rain added to one view, a mod at a time](docs/demo/mods.webp)

Animals from Untitled Duck, Deer Mod and Lovely Snails, then Simply Tents, Traveler's Backpack, Farmer's Delight, Waystones and Particle Rain. 73 other mods have been run with Pearl all at once, and later with Sodium alongside them. What each one was seen doing is listed under [mods tried](COMPATIBILITY.md#mods-tried). A mod that is not on the list may or may not work.

## Settings

Pearl offers to download [Sodium](USING.md#sodium), and its video settings lead to the shader packs.

![Pearl's entry in Sodium's video settings](docs/demo/sodium-settings.jpg)

Switch packs while you play, and change a pack's own settings in the game.

<table>
<tr>
<td width="50%"><img src="docs/demo/pack-list.jpg" alt="The list of shader packs"></td>
<td width="50%"><img src="docs/demo/pack-settings.jpg" alt="The settings of one pack"></td>
</tr>
</table>

## Get it

No release has been published yet, so for now you [build it yourself](DEVELOPMENT.md). Try it in a separate instance. Vanilla single-player has been tested in the Overworld, Nether and End, online play has not. Removing the mod gives you the game's own renderer back.

## License

Pearl is free software under the [GNU General Public License](LICENSE), version 3 or later. You may use, change and share it. If you share a changed version, it must stay under the same license, with its source code. [NOTICE.txt](NOTICE.txt) adds the permission to combine it with Minecraft and Fabric Loader, which have other licenses. The open-source libraries inside are listed in [THIRD-PARTY.txt](THIRD-PARTY.txt).

The pictures show [BSL](https://modrinth.com/shader/bsl-shaders) by Capt Tatsu, [Photon](https://modrinth.com/shader/photon-shader) by SixthSurge, [Bliss](https://modrinth.com/shader/bliss-shader) (a Chocapic13' Shaders edit), [Solas](https://modrinth.com/shader/solas-shader) by Septonious and [Complementary Reimagined](https://modrinth.com/shader/complementary-reimagined). The packs are not part of Pearl.

Pearl is not an official Minecraft product. It is not approved by or associated with Mojang or Microsoft.
